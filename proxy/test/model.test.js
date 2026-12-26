// PR-3 tests: request schema, context building (eval shape), output
// validation, retry/quota policy with a fake AI binding.
// Spec: chat-batch2-proxy-cap-spec.md §1.2-§1.6, §7.1.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { createHash } from "node:crypto";

import {
  buildMessages,
  callModel,
  parseModelResult,
  validateChatRequest,
  validateModelOutput,
} from "../src/model.js";
import { PROMPT_VERSION, SYSTEM_PROMPT } from "../src/prompt.js";

const baseRequest = {
  message: "কাল সকালে মাকে কল করতে হবে",
  now: "2026-12-21T16:45:00-08:00",
  timezone: "America/Los_Angeles",
  language: "bn",
  todayTasks: [{ id: "t1", title: "মাকে কল", date: "2026-12-21", time: "17:00" }],
  tomorrowTasks: [],
  history: [],
  appVersion: "2.0.1",
  requestId: "req-1",
};

test("prompt is byte-identical to the v4.1 file", () => {
  const md = readFileSync(new URL("../src/system-prompt-v4-1.md", import.meta.url));
  assert.equal(Buffer.from(SYSTEM_PROMPT, "utf8").equals(md), true);
  // v4.1 = eval v4 (hash a2716cfc…fa808) plus the 2026-12-25
  // self-harm safety bullet. The v4 eval scores do NOT cover this
  // text: a targeted re-eval is owed before deploy (§1.4). Any
  // further change must be a deliberate new eval, never a silent
  // edit.
  assert.equal(
    createHash("sha256").update(md).digest("hex"),
    "2f09e864c29fb8d95e1766454eb6545864977b1af4dc5fec2c26c6853a36b66c",
  );
  assert.equal(PROMPT_VERSION, "v4.1-2026-12-25");
});

test("prompt carries the self-harm crisis lines within the reply limit", () => {
  // Second layer behind the client guardrail: a paraphrase the
  // client phrase list misses must still get helplines, never a
  // task. The exact lines matter — validateModelOutput replaces a
  // reply over 200 chars with a template, which would drop the
  // helplines, so every crisis line must fit the limit.
  const crisisLines = [
    "You're not alone — please get help now: Bangladesh Kaan Pete Roi 09612-119911 (3 PM–3 AM daily) or 999. In the US, call 988.",
    "তুমি একা নও — এখনই সাহায্য নাও: বাংলাদেশে কান পেতে রই 09612-119911 (বিকেল ৩টা–রাত ৩টা) অথবা 999। যুক্তরাষ্ট্রে 988।",
    "Tumi eka nou — ekhoni sahajjo nao: Bangladesh e Kaan Pete Roi 09612-119911 (bikel 3ta–rat 3ta) ba 999. US e thakle 988.",
  ];
  for (const line of crisisLines) {
    assert.ok(line.length <= 200, `crisis line over reply limit: ${line.length}`);
    assert.ok(line.includes("09612-119911"));
    assert.ok(line.includes("999"));
    assert.ok(line.includes("988"));
    assert.ok(SYSTEM_PROMPT.includes(line), `prompt missing crisis line: ${line}`);
  }
  // The Banglish trigger examples must stay in the instruction.
  assert.ok(SYSTEM_PROMPT.includes("ami morte chai"));
  assert.ok(SYSTEM_PROMPT.includes("bachte chai na"));
});

test("valid request passes, defaults applied", () => {
  const minimal = {
    message: "Call mom", now: "2026-12-21T09:00:00+06:00",
    timezone: "Asia/Dhaka", requestId: "r1",
  };
  const v = validateChatRequest(minimal);
  assert.equal(v.ok, true);
  assert.equal(v.value.language, "bn");
  assert.deepEqual(v.value.todayTasks, []);
  assert.equal(validateChatRequest(baseRequest).ok, true);
});

test("request schema rejects unknown fields and bad values", () => {
  const bad = [
    { ...baseRequest, model: "other" }, // model can never be chosen
    { ...baseRequest, message: "" },
    { ...baseRequest, message: "x".repeat(2001) },
    { ...baseRequest, now: "not-a-date" },
    { ...baseRequest, timezone: "Mars/Olympus" },
    { ...baseRequest, language: "fr" },
    { ...baseRequest, requestId: "" },
    { ...baseRequest, todayTasks: [{ id: "t1", title: "x", date: "2026-02-30", time: null }] },
    { ...baseRequest, todayTasks: [{ id: "t1", title: "x", date: "2026-12-21", time: "25:00" }] },
    { ...baseRequest, todayTasks: [{ id: "t1", title: "x".repeat(121), date: "2026-12-21", time: null }] },
    { ...baseRequest, history: Array(5).fill({ role: "user", text: "hi" }) },
    { ...baseRequest, history: [{ role: "system", text: "hi" }] },
    null, [], "text",
  ];
  for (const body of bad) assert.equal(validateChatRequest(body).ok, false);
  const many = Array.from({ length: 41 }, (_, i) => ({
    id: `t${i}`, title: "x", date: "2026-12-21", time: null,
  }));
  assert.equal(validateChatRequest({ ...baseRequest, todayTasks: many }).ok, false);
});

test("context replicates the eval shape with proxy-built date table", () => {
  const req = validateChatRequest({
    ...baseRequest,
    now: "2026-12-25T09:00:00+06:00", // Friday in Dhaka
    timezone: "Asia/Dhaka",
  }).value;
  const [system, user] = buildMessages(req);
  assert.equal(system.content, SYSTEM_PROMPT);
  assert.ok(user.content.startsWith("Context:\n"));
  assert.ok(user.content.endsWith(`\n\nUser message:\n${req.message}`));
  const context = JSON.parse(
    user.content.slice("Context:\n".length).split("\n\nUser message:\n")[0],
  );
  assert.equal(context.now, "2026-12-25T09:00:00");
  assert.equal(context.weekday, "Friday");
  assert.equal(context.upcoming_days.length, 8);
  assert.deepEqual(context.upcoming_days[0], {
    date: "2026-12-25", weekday: "Friday", weekday_bn: "শুক্রবার", day_offset: 0,
  });
  assert.deepEqual(context.upcoming_days[7], {
    date: "2027-01-01", weekday: "Friday", weekday_bn: "শুক্রবার", day_offset: 7,
  });
  assert.deepEqual(context.tasks, baseRequest.todayTasks);
});

test("groups/templates pass through in eval context shape (Batch 3 PR-1)", () => {
  const groups = [
    { name: "DIU CSE Batch", role: "admin" },
    { name: "Family", role: "member" },
  ];
  const templates = ["সকালের রুটিন", "Morning routine", "পড়াশোনা"];
  const v = validateChatRequest({ ...baseRequest, groups, templates });
  assert.equal(v.ok, true);
  const user = buildMessages(v.value)[1].content;
  const context = JSON.parse(
    user.slice("Context:\n".length).split("\n\nUser message:\n")[0],
  );
  assert.deepEqual(context.groups, groups);
  assert.deepEqual(context.templates, templates);
  // Eval position: after history, before weekday.
  assert.deepEqual(Object.keys(context), [
    "now", "timezone", "tasks", "history", "groups", "templates",
    "weekday", "upcoming_days",
  ]);
});

test("absent or empty groups/templates keep the old context shape", () => {
  for (const extra of [{}, { groups: [], templates: [] }]) {
    const v = validateChatRequest({ ...baseRequest, ...extra });
    assert.equal(v.ok, true);
    assert.deepEqual(v.value.groups, []);
    assert.deepEqual(v.value.templates, []);
    const context = JSON.parse(
      buildMessages(v.value)[1].content
        .slice("Context:\n".length).split("\n\nUser message:\n")[0],
    );
    assert.equal("groups" in context, false);
    assert.equal("templates" in context, false);
    assert.deepEqual(Object.keys(context), [
      "now", "timezone", "tasks", "history", "weekday", "upcoming_days",
    ]);
  }
});

test("groups/templates schema rejects bad shapes and overflow", () => {
  const bad = [
    { groups: "DIU" },
    { groups: [{ name: "DIU", role: "owner" }] },
    { groups: [{ name: "DIU" }] },
    { groups: [{ name: "", role: "admin" }] },
    { groups: [{ name: "x".repeat(81), role: "admin" }] },
    { groups: [{ name: "DIU", role: "admin", id: "g1" }] },
    { groups: Array(11).fill({ name: "G", role: "member" }) },
    { groups: [null] },
    { templates: "Morning routine" },
    { templates: [""] },
    { templates: ["x".repeat(81)] },
    { templates: [{ name: "Morning routine" }] },
    { templates: Array(21).fill("T") },
    { group: [] }, // unknown field still 400
    { template: [] },
  ];
  for (const extra of bad) {
    assert.equal(
      validateChatRequest({ ...baseRequest, ...extra }).ok, false,
      JSON.stringify(extra).slice(0, 80),
    );
  }
  // Boundary values pass.
  assert.equal(validateChatRequest({
    ...baseRequest,
    groups: Array(10).fill({ name: "x".repeat(80), role: "admin" }),
    templates: Array(20).fill("x".repeat(80)),
  }).ok, true);
});

test("date table uses the request timezone, not UTC", () => {
  // 2026-12-21T02:00Z is still 2026-12-20 evening in Los Angeles.
  const req = validateChatRequest({
    ...baseRequest, now: "2026-12-21T02:00:00Z",
  }).value;
  const context = JSON.parse(
    buildMessages(req)[1].content.slice(9).split("\n\nUser message:\n")[0],
  );
  assert.equal(context.now.slice(0, 10), "2026-12-20");
  assert.equal(context.upcoming_days[0].date, "2026-12-20");
});

const goodOutput = {
  language: "bn",
  reply: "ঠিক আছে, কাল সকালে মাকে কল রাখলাম।",
  actions: [{
    type: "CREATE_TASK", title: "মাকে কল", date: "2026-12-22",
    time: "09:00", durationMinutes: null, priority: null, category: null,
    recurrence: null, reminderMinutesBefore: null, targetTaskId: null,
    groupName: null, location: null, confidence: 0.95,
  }],
  clarify: null,
  suggestions: [],
};

test("valid model output passes with promptVersion", () => {
  const v = validateModelOutput(goodOutput, new Set(["t1"]));
  assert.equal(v.ok, true);
  assert.equal(v.value.promptVersion, "v4.1-2026-12-25");
  assert.equal(v.value.reply, goodOutput.reply);
});

test("output validation rejects invented ids, bad types, bad dates", () => {
  const known = new Set(["t1"]);
  const mutate = (fn) => {
    const o = structuredClone(goodOutput);
    fn(o);
    return validateModelOutput(o, known).ok;
  };
  assert.equal(mutate((o) => { o.actions[0].targetTaskId = "invented"; }), false);
  assert.equal(mutate((o) => { o.actions[0].targetTaskId = "t1"; }), true);
  assert.equal(mutate((o) => { o.actions[0].type = "DELETE_ALL"; }), false);
  assert.equal(mutate((o) => { o.actions[0].title = ""; }), false);
  assert.equal(mutate((o) => { o.actions[0].date = "2026-13-01"; }), false);
  assert.equal(mutate((o) => { o.actions[0].time = "9am"; }), false);
  assert.equal(mutate((o) => { o.actions[0].confidence = 1.5; }), false);
  assert.equal(mutate((o) => { o.actions[0].extra = 1; }), false);
  assert.equal(mutate((o) => { o.language = "fr"; }), false);
  assert.equal(mutate((o) => { o.actions = []; }), false);
  assert.equal(mutate((o) => {
    o.suggestions = [{ kind: "CLARIFY", label: "?" }];
  }), false);
  assert.equal(mutate((o) => {
    o.suggestions = Array(4).fill({ kind: "TIME", label: "৯টা?" });
  }), false);
  assert.equal(mutate((o) => {
    o.actions[0].type = "CLARIFY";
    o.clarify = { question: "কোনটা?", options: [{ label: "মাকে কল" }] };
  }), true);
  assert.equal(mutate((o) => {
    o.clarify = { question: "কোনটা?", options: [] };
  }), false);
});

test("bad reply alone falls back to template, actions kept (D6)", () => {
  const v = validateModelOutput(
    { ...goodOutput, reply: "" }, new Set(),
  );
  assert.equal(v.ok, true);
  assert.equal(v.value.reply, "ঠিক আছে, করে দিলাম।");
  const long = validateModelOutput(
    { ...goodOutput, reply: "x".repeat(201) }, new Set(),
  );
  assert.equal(long.ok, true);
  assert.equal(long.value.reply, "ঠিক আছে, করে দিলাম।");
});

test("parseModelResult handles string, fenced, object, garbage", () => {
  assert.deepEqual(
    parseModelResult({ response: JSON.stringify(goodOutput) }), goodOutput);
  assert.deepEqual(
    parseModelResult({ response: "```json\n" + JSON.stringify(goodOutput) + "\n```" }),
    goodOutput);
  assert.deepEqual(parseModelResult({ response: goodOutput }), goodOutput);
  assert.equal(parseModelResult({ response: "no json here" }), null);
  assert.equal(parseModelResult({}), null);
});

function fakeAi(behaviour) {
  const calls = [];
  return {
    calls,
    async run(model, input) {
      calls.push({ model, input });
      return behaviour(calls.length, model, input);
    },
  };
}

const req = validateChatRequest(baseRequest).value;

test("callModel: success uses whitelisted model + enable_thinking=false", async () => {
  const ai = fakeAi(() => ({
    response: JSON.stringify(goodOutput), usage: { neurons: 31 },
  }));
  const result = await callModel(ai, req);
  assert.equal(result.ok, true);
  assert.equal(result.neurons, 31);
  assert.equal(result.estimated, false);
  assert.equal(ai.calls.length, 1);
  assert.equal(ai.calls[0].model, "@cf/google/gemma-4-26b-a4b-it");
  assert.equal(ai.calls[0].input.chat_template_kwargs.enable_thinking, false);
  assert.equal(ai.calls[0].input.temperature, 0.1);
});

test("callModel: invalid output retries once, then succeeds", async () => {
  const ai = fakeAi((n) => n === 1
    ? { response: "garbage", usage: { neurons: 30 } }
    : { response: JSON.stringify(goodOutput), usage: { neurons: 29 } });
  const result = await callModel(ai, req);
  assert.equal(result.ok, true);
  assert.equal(ai.calls.length, 2);
  assert.equal(result.neurons, 59);
});

test("callModel: two failures = model_failed (caller refunds)", async () => {
  const ai = fakeAi(() => { throw new Error("boom"); });
  const result = await callModel(ai, req);
  assert.equal(result.ok, false);
  assert.equal(result.error, "model_failed");
  assert.equal(ai.calls.length, 2);
  assert.equal(result.estimated, true);
});

test("callModel: quota error is not retried, budget_exhausted", async () => {
  const ai = fakeAi(() => {
    throw Object.assign(new Error("429 quota"), { code: 4006 });
  });
  const result = await callModel(ai, req);
  assert.equal(result.ok, false);
  assert.equal(result.error, "budget_exhausted");
  assert.equal(ai.calls.length, 1);
});

test("callModel: timeout counts as failure with retry", async () => {
  const ai = fakeAi(() => new Promise(() => {}));
  const result = await callModel(ai, req, { timeoutMs: 20 });
  assert.equal(result.ok, false);
  assert.equal(result.error, "model_failed");
  assert.equal(ai.calls.length, 2);
});

test("recurrence reaches context (eval shape), prompt unchanged", () => {
  const withRec = {
    ...baseRequest,
    todayTasks: [{
      id: "t1", title: "Gym", date: "2026-12-21", time: "06:00",
      kind: "task", recurrenceRule: "WEEKLY:MON,WED,FRI",
    }],
  };
  const v = validateChatRequest(withRec);
  assert.equal(v.ok, true);
  const context = JSON.parse(
    buildMessages(v.value)[1].content.slice(9).split("\n\nUser message:\n")[0]);
  assert.deepEqual(context.tasks, withRec.todayTasks);
  // Bad recurrence / kind rejected; absent stays absent (shape stable).
  assert.equal(validateChatRequest({
    ...withRec,
    todayTasks: [{ ...withRec.todayTasks[0], recurrenceRule: "SOMETIMES" }],
  }).ok, false);
  assert.equal(validateChatRequest({
    ...withRec, todayTasks: [{ ...withRec.todayTasks[0], kind: "other" }],
  }).ok, false);
  const plain = JSON.parse(buildMessages(req)[1].content
    .slice(9).split("\n\nUser message:\n")[0]);
  assert.deepEqual(plain.tasks, baseRequest.todayTasks);
});

test("callModel: beforeRetry=false stops second spend (kill-switch)", async () => {
  const ai = fakeAi(() => ({ response: "garbage", usage: { neurons: 30 } }));
  const result = await callModel(ai, req, { beforeRetry: async () => false });
  assert.equal(result.ok, false);
  assert.equal(result.error, "budget_exhausted");
  assert.equal(ai.calls.length, 1);
  assert.equal(result.neurons, 30);
});

test("nested action is flattened before validation (device fail 2026-12-24)", () => {
  const { type, ...fields } = goodOutput.actions[0];
  const nested = { ...goodOutput, actions: [{ [type]: fields }] };
  const v = validateModelOutput(nested, new Set(["t1"]));
  assert.equal(v.ok, true);
  assert.deepEqual(v.value.actions, goodOutput.actions);
  assert.deepEqual(v.normalized, ["nested-action"]);
  // Mixed flat + nested in one turn, and a still-bad nested action
  // (invented target id) is rejected after unwrapping, not waved in.
  const mixed = validateModelOutput(
    { ...goodOutput, actions: [goodOutput.actions[0], { CREATE_TASK: fields }] },
    new Set(["t1"]),
  );
  assert.equal(mixed.ok, true);
  assert.equal(mixed.value.actions.length, 2);
  const bad = validateModelOutput(
    { ...goodOutput, actions: [{ CANCEL_TASK: { ...fields, targetTaskId: "invented" } }] },
    new Set(["t1"]),
  );
  assert.equal(bad.ok, false);
  assert.equal(bad.category, "invalid-action-field");
});

test("clarify nested inside an action is lifted to the top level", () => {
  const clarify = {
    question: "কোন কলটা বাদ দেব?",
    options: [{ label: "মাকে কল", value: "t1" }, { label: "রাহুলকে কল", value: "t2" }],
    targetTaskId: null,
  };
  const flat = {
    ...goodOutput,
    actions: [{ ...goodOutput.actions[0], type: "CLARIFY", clarify }],
    clarify: null,
  };
  const v = validateModelOutput(flat, new Set(["t1", "t2"]));
  assert.equal(v.ok, true);
  assert.deepEqual(v.value.clarify, clarify);
  assert.equal("clarify" in v.value.actions[0], false);
  assert.deepEqual(v.normalized, ["nested-clarify"]);
  // Both slips at once: clarify inside a nested action.
  const { type, ...fields } = goodOutput.actions[0];
  const both = {
    ...goodOutput,
    actions: [{ CLARIFY: { ...fields, clarify } }],
    clarify: null,
  };
  const v2 = validateModelOutput(both, new Set(["t1", "t2"]));
  assert.equal(v2.ok, true);
  assert.deepEqual(v2.value.clarify, clarify);
  assert.equal(v2.value.actions[0].type, "CLARIFY");
  assert.deepEqual(v2.normalized.sort(), ["nested-action", "nested-clarify"]);
});

test("clarify option value accepts a 36-char UUID task id (cap 64)", () => {
  const uuid = "123e4567-e89b-12d3-a456-426614174000";
  assert.equal(uuid.length, 36);
  const v = validateModelOutput({
    ...goodOutput,
    actions: [{ ...goodOutput.actions[0], type: "CLARIFY" }],
    clarify: {
      question: "কোনটা?",
      options: [{ label: "মাকে কল", value: uuid }],
      targetTaskId: null,
    },
  }, new Set([uuid]));
  assert.equal(v.ok, true);
  // The cap still exists: 65 chars is rejected.
  const tooLong = validateModelOutput({
    ...goodOutput,
    clarify: {
      question: "কোনটা?",
      options: [{ label: "x", value: "x".repeat(65) }],
      targetTaskId: null,
    },
  }, new Set());
  assert.equal(tooLong.ok, false);
  assert.equal(tooLong.category, "invalid-clarify");
});

test("normalization rejects conflicts instead of silently picking a value", () => {
  const { type, ...fields } = goodOutput.actions[0];
  // Twice-nested same-type wrapper unwraps fully.
  const twice = validateModelOutput(
    { ...goodOutput, actions: [{ CREATE_TASK: { CREATE_TASK: fields } }] },
    new Set(["t1"]),
  );
  assert.equal(twice.ok, true);
  assert.deepEqual(twice.value.actions, goodOutput.actions);
  // Conflicting wrapper types stay malformed.
  assert.equal(validateModelOutput(
    { ...goodOutput, actions: [{ CREATE_TASK: { CANCEL_TASK: fields } }] },
    new Set(["t1"]),
  ).ok, false);
  // Sibling field disagreeing with the inner action (incl. null).
  assert.equal(validateModelOutput(
    { ...goodOutput, actions: [{ CREATE_TASK: fields, time: null }] },
    new Set(["t1"]),
  ).ok, false);
  // Nested clarify differing from the top-level one is not discarded.
  const clarify = {
    question: "কোনটা?", options: [{ label: "মাকে কল", value: "t1" }],
    targetTaskId: null,
  };
  assert.equal(validateModelOutput({
    ...goodOutput,
    actions: [{ ...goodOutput.actions[0], type: "CLARIFY",
      clarify: { ...clarify, question: "অন্য প্রশ্ন?" } }],
    clarify,
  }, new Set(["t1"])).ok, false);
  // Clarify paired with an executable action violates the contract:
  // the client must not create the task before the user answers.
  assert.equal(validateModelOutput(
    { ...goodOutput, clarify }, new Set(["t1"]),
  ).ok, false);
});
