import { mkdirSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import {
  buildGeminiToolDeclarations,
  GeminiMcpAgent,
  mcpInitializeAndListTools,
  phoneGet,
  readGeminiApiKeyFromLocalProperties,
  startLocalMcpServer,
  type ToolCallTrace,
} from "./harness_client.js";
import { SCENARIOS_50, type ScenarioContext } from "./scenarios_50.js";

const REPORT_PATH =
  process.env.CALLPILOT_REPORT_PATH ?? "./mcp_50_scenarios_report.json";

interface ScenarioResultRecord {
  id: number;
  tier: string;
  title: string;
  passed: boolean;
  duration_ms: number;
  error: string | null;
  tools_called: Array<{ name: string; isError: boolean; deliveryStatus: string | null }>;
  fcm_pushes: Array<{ kind: string; ttlSeconds: number; delivered: boolean }>;
  replies_preview: string[];
}

function parseArgs(): { onlyIds: Set<number> | null; fromId: number; model: string } {
  const args = process.argv.slice(2);
  let onlyIds: Set<number> | null = null;
  let fromId = 1;
  let model = "gemini-3.5-flash-lite";
  for (let i = 0; i < args.length; i++) {
    if (args[i] === "--only" && args[i + 1]) {
      onlyIds = new Set(
        args[i + 1]
          .split(",")
          .map((s) => Number(s.trim()))
          .filter((n) => !Number.isNaN(n)),
      );
      i++;
    } else if (args[i] === "--from" && args[i + 1]) {
      fromId = Number(args[i + 1]) || 1;
      i++;
    } else if (args[i] === "--model" && args[i + 1]) {
      model = args[i + 1];
      i++;
    }
  }
  return { onlyIds, fromId, model };
}

async function waitForAndroidHarness(timeoutMs = 30_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    try {
      const h = await phoneGet<{ ok: boolean }>("/health");
      if (h.ok) return;
    } catch {
      // keep waiting
    }
    await new Promise((r) => setTimeout(r, 500));
  }
  throw new Error("Android Robolectric phone harness on http://127.0.0.1:8789 did not become ready.");
}

async function main(): Promise<void> {
  const { onlyIds, fromId, model } = parseArgs();
  const apiKey = readGeminiApiKeyFromLocalProperties();

  await waitForAndroidHarness();
  const env = await startLocalMcpServer();

  try {
    await env.resetAll();
    const { instructions, tools } = await mcpInitializeAndListTools();
    if (tools.length !== 18) {
      throw new Error(`Expected 18 MCP tools from tools/list, got ${tools.length}`);
    }
    const geminiTools = buildGeminiToolDeclarations(tools);
    const systemInstruction = [
      "You are an intelligent AI assistant connected to the user's CallPilot Android phone via MCP.",
      "Follow every CallPilot MCP server instruction below strictly and thoroughly.",
      "Never fabricate phone numbers or tool results. Always execute the real tools needed and give a concise, accurate final answer.",
      "",
      instructions,
    ].join("\n");

    const selected = SCENARIOS_50.filter((s) =>
      onlyIds ? onlyIds.has(s.id) : s.id >= fromId,
    );

    console.log(
      `=== CallPilot 50-Scenario Sequential Cold-Run Suite (${selected.length} scenarios, model=${model}) ===`,
    );

    const results: ScenarioResultRecord[] = [];
    let passedCount = 0;

    for (const scenario of selected) {
      const t0 = Date.now();
      await env.resetAll();

      const ctx: ScenarioContext = {
        env,
        allToolCalls: [],
        turnReplies: [],
        turnToolCalls: [],
        scratch: {},
      };

      let passed = false;
      let errMsg: string | null = null;

      try {
        if (scenario.setup) {
          await scenario.setup(ctx);
        }
        const agent = new GeminiMcpAgent(apiKey, systemInstruction, geminiTools, model);

        for (const turn of scenario.turns) {
          if (turn.beforeTurn) {
            await turn.beforeTurn(ctx);
          }
          const { replyText, toolCalls } = await agent.sendUserTurn(turn.prompt);
          ctx.turnReplies.push(replyText);
          ctx.turnToolCalls.push(toolCalls);
          ctx.allToolCalls.push(...toolCalls);
          if (turn.afterTurn) {
            await turn.afterTurn(ctx);
          }
        }

        await scenario.verify(ctx);
        passed = true;
        passedCount++;
      } catch (err) {
        errMsg = err instanceof Error ? err.message : String(err);
      }

      const durationMs = Date.now() - t0;
      const statusTag = passed ? "PASS" : "FAIL";
      const toolNames = ctx.allToolCalls.map((c) => `${c.name}${c.isError ? "(ERR)" : ""}`).join(", ");
      console.log(
        `[${String(scenario.id).padStart(2, "0")}/50] ${statusTag} (${(durationMs / 1000).toFixed(1)}s) ${scenario.tier} — ${scenario.title}`,
      );
      console.log(`        tools: [${toolNames || "none"}] | fcm: ${env.fcmLog.length}`);
      if (!passed && errMsg) {
        console.log(`        ERROR: ${errMsg}`);
        for (const tc of ctx.allToolCalls) {
          console.log(`        CALL ${tc.name} (${tc.deliveryStatus ?? (tc.isError ? "ERR" : "OK")}): ${JSON.stringify(tc.args).slice(0, 900)}`);
        }
        if (ctx.turnReplies.length > 0) {
          console.log(`        LAST REPLY: ${ctx.turnReplies[ctx.turnReplies.length - 1].slice(0, 240).replace(/\n/g, " ")}`);
        }
      }

      results.push({
        id: scenario.id,
        tier: scenario.tier,
        title: scenario.title,
        passed,
        duration_ms: durationMs,
        error: errMsg,
        tools_called: ctx.allToolCalls.map((c: ToolCallTrace) => ({
          name: c.name,
          isError: c.isError,
          deliveryStatus: c.deliveryStatus,
        })),
        fcm_pushes: env.fcmLog.map((p) => ({
          kind: p.kind,
          ttlSeconds: p.ttlSeconds,
          delivered: p.deliveredToPhone,
        })),
        replies_preview: ctx.turnReplies.map((r) => r.slice(0, 400)),
      });

      mkdirSync(dirname(REPORT_PATH), { recursive: true });
      writeFileSync(
        REPORT_PATH,
        JSON.stringify(
          {
            generated_at: new Date().toISOString(),
            model,
            total_run: results.length,
            passed: passedCount,
            failed: results.length - passedCount,
            results,
          },
          null,
          2,
        ),
        "utf8",
      );
    }

    console.log(
      `\n=== SUMMARY: ${passedCount}/${results.length} PASSED, ${results.length - passedCount} FAILED ===`,
    );
    if (passedCount < results.length) {
      const failedIds = results.filter((r) => !r.passed).map((r) => r.id);
      console.log(`Failed IDs: ${failedIds.join(", ")}`);
      process.exit(1);
    }
  } finally {
    await env.close();
  }
}

main().catch((err) => {
  console.error("FATAL RUNNER ERROR:", err);
  process.exit(2);
});
