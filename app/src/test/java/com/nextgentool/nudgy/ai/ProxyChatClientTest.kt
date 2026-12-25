package com.nextgentool.nudgy.ai

import com.nextgentool.nudgy.analytics.RemoteConfigValues
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/**
 * Batch 3 PR-2 — proxy client contract tests (spec §3, §8 PR-2).
 *
 * Fake transport + fake token provider: no network, no Firebase.
 * Pins: context trimmed to the Worker's limits before sending (a
 * 400 must never burn a turn), body fitted under 16 KiB, every
 * error code mapped per §3.3, 401 force-refresh / network /
 * rate-limit retries all reusing the same requestId, and the
 * second-layer response validation rejecting what the proxy would
 * never send. Real-token end-to-end is the device gate (PR-2 §8),
 * not provable here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProxyChatClientTest {

    private class FakeTokenProvider(
        var token: String? = "token-1",
        var refreshedToken: String? = "token-2"
    ) : IdTokenProvider {
        var refreshCalls = 0
        override suspend fun idToken(forceRefresh: Boolean): String? {
            if (!forceRefresh) return token
            refreshCalls++
            return refreshedToken
        }
    }

    private data class RecordedCall(
        val method: String,
        val url: String,
        val token: String,
        val body: String?
    )

    private class FakeTransport(
        private val outcomes: ArrayDeque<Any>
    ) : ProxyTransport {
        val calls = mutableListOf<RecordedCall>()
        override suspend fun execute(
            method: String,
            url: String,
            bearerToken: String,
            jsonBody: String?
        ): ProxyHttpResponse {
            calls.add(RecordedCall(method, url, bearerToken, jsonBody))
            return when (val next = outcomes.removeFirst()) {
                is ProxyHttpResponse -> next
                is IOException -> throw next
                else -> error("unexpected fake outcome: $next")
            }
        }
    }

    private fun client(
        transport: FakeTransport,
        tokens: FakeTokenProvider = FakeTokenProvider()
    ) = ProxyChatClient(
        tokenProvider = tokens,
        transport = transport,
        baseUrl = "https://proxy.example",
        rateLimitRetryDelayMs = 0L,
        sleeper = { }
    )

    private fun request(
        message: String = "কাল সকালে মাকে কল করতে হবে",
        todayTasks: List<ProxyTaskContext> = listOf(
            ProxyTaskContext("t1", "মাকে কল", "2026-12-21", "17:00", "task", null)
        ),
        tomorrowTasks: List<ProxyTaskContext> = emptyList(),
        history: List<ProxyHistoryEntry> = emptyList(),
        groups: List<ProxyGroupContext> = emptyList(),
        templates: List<String> = emptyList(),
        requestId: String = "req-1"
    ) = ProxyChatRequest(
        message = message,
        now = "2026-12-21T19:30:00-08:00",
        timezone = "America/Los_Angeles",
        language = "bn",
        todayTasks = todayTasks,
        tomorrowTasks = tomorrowTasks,
        history = history,
        groups = groups,
        templates = templates,
        appVersion = "2.0.1",
        requestId = requestId
    )

    private val capJson =
        """{"used":1,"freeLimit":5,"rewardedGranted":0,"remaining":4,"rewardedAvailable":true}"""

    private fun successBody(
        actions: String = """[{"type":"CREATE_TASK","title":"মাকে কল","date":"2026-12-22","time":"09:00","confidence":0.95}]""",
        clarify: String = "null",
        suggestions: String = "[]",
        reply: String = "ঠিক আছে, কাল সকালে মাকে কল করার task রাখলাম।",
        language: String = "bn"
    ) = """{"promptVersion":"v3","language":"$language","reply":"$reply",""" +
        """"actions":$actions,"clarify":$clarify,"suggestions":$suggestions,"cap":$capJson}"""

    // ---- request building ----

    @Test
    fun `request body carries exactly the contract fields`() = runTest {
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, successBody()))))
        val result = client(transport).chat(
            request(
                history = listOf(ProxyHistoryEntry("user", "আগের কথা")),
                groups = listOf(ProxyGroupContext("DIU CSE", "admin")),
                templates = listOf("সকালের রুটিন")
            )
        )
        assertTrue(result is ProxyChatResult.Success)
        val call = transport.calls.single()
        assertEquals("POST", call.method)
        assertEquals("https://proxy.example/v1/chat", call.url)
        assertEquals("token-1", call.token)
        val body = JSONObject(call.body!!)
        assertEquals(
            setOf(
                "message", "now", "timezone", "language", "todayTasks",
                "tomorrowTasks", "history", "groups", "templates",
                "appVersion", "requestId"
            ),
            body.keys().asSequence().toSet()
        )
        val task = body.getJSONArray("todayTasks").getJSONObject(0)
        assertEquals("t1", task.getString("id"))
        assertEquals("17:00", task.getString("time"))
        assertEquals("task", task.getString("kind"))
        assertFalse(task.has("recurrenceRule"))
    }

    @Test
    fun `empty groups and templates are omitted, keeping the old context shape`() = runTest {
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, successBody()))))
        client(transport).chat(request())
        val body = JSONObject(transport.calls.single().body!!)
        assertFalse(body.has("groups"))
        assertFalse(body.has("templates"))
    }

    @Test
    fun `context is trimmed to contract limits before sending`() = runTest {
        val manyTasks = (1..30).map {
            ProxyTaskContext("t$it", "কাজ $it " + "x".repeat(200), "2026-12-21")
        }
        val manyTomorrow = (31..55).map {
            ProxyTaskContext("t$it", "কালকের কাজ $it", "2026-12-22")
        }
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, successBody()))))
        client(transport).chat(
            request(
                todayTasks = manyTasks,
                tomorrowTasks = manyTomorrow,
                history = (1..6).map { ProxyHistoryEntry("user", "h$it " + "y".repeat(600)) },
                groups = (1..12).map { ProxyGroupContext("g$it", "member") },
                templates = (1..25).map { "template $it" }
            )
        )
        val body = JSONObject(transport.calls.single().body!!)
        val today = body.getJSONArray("todayTasks")
        val tomorrow = body.getJSONArray("tomorrowTasks")
        assertEquals(40, today.length() + tomorrow.length())
        assertEquals(120, today.getJSONObject(0).getString("title").length)
        val history = body.getJSONArray("history")
        assertEquals(4, history.length())
        assertTrue(history.getJSONObject(0).getString("text").startsWith("h3"))
        assertEquals(500, history.getJSONObject(0).getString("text").length)
        assertEquals(10, body.getJSONArray("groups").length())
        assertEquals(20, body.getJSONArray("templates").length())
    }

    @Test
    fun `invalid optional task fields drop to null instead of 400-ing the turn`() = runTest {
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, successBody()))))
        client(transport).chat(
            request(
                todayTasks = listOf(
                    ProxyTaskContext(
                        "t1", "কাজ", "2026-12-21",
                        time = "25:99", kind = "weird", recurrenceRule = "FREQ=DAILY"
                    ),
                    ProxyTaskContext("t2", "ভুল তারিখ", "2026-02-30")
                )
            )
        )
        val body = JSONObject(transport.calls.single().body!!)
        val today = body.getJSONArray("todayTasks")
        // Impossible-date task dropped entirely; the other survives
        // with its invalid optionals nulled/omitted.
        assertEquals(1, today.length())
        val task = today.getJSONObject(0)
        assertTrue(task.isNull("time"))
        assertFalse(task.has("kind"))
        assertFalse(task.has("recurrenceRule"))
    }

    @Test
    fun `body is fitted under 16 KiB by dropping context, message intact`() = runTest {
        // Bengali titles are 3 bytes/char in UTF-8: 40 x 120 chars
        // plus history blows past 16 KiB without shrinking.
        val fat = (1..40).map {
            ProxyTaskContext("t$it", "ক".repeat(120), "2026-12-21")
        }
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, successBody()))))
        val message = "এই message-টা কাটা যাবে না"
        client(transport).chat(
            request(
                message = message,
                todayTasks = fat,
                history = (1..4).map { ProxyHistoryEntry("user", "ক".repeat(500)) }
            )
        )
        val sent = transport.calls.single().body!!
        assertTrue(sent.toByteArray(Charsets.UTF_8).size <= 16 * 1024)
        assertEquals(message, JSONObject(sent).getString("message"))
    }

    @Test
    fun `blank or overlong message never reaches the network`() = runTest {
        val transport = FakeTransport(ArrayDeque())
        val blank = client(transport).chat(request(message = "   "))
        val overlong = client(transport).chat(request(message = "x".repeat(2001)))
        assertEquals(
            ProxyErrorKind.INVALID_REQUEST,
            (blank as ProxyChatResult.Failure).kind
        )
        assertEquals(
            ProxyErrorKind.INVALID_REQUEST,
            (overlong as ProxyChatResult.Failure).kind
        )
        assertTrue(transport.calls.isEmpty())
    }

    // ---- success + second-layer validation ----

    @Test
    fun `success response parses actions clarify suggestions and cap`() = runTest {
        val body = successBody(
            actions = """[{"type":"CANCEL_TASK","title":"মাকে কল","targetTaskId":"t1","confidence":0.9}]""",
            clarify = """{"question":"শুধু আজকেরটা, নাকি সবগুলো?","options":[{"label":"শুধু আজকেরটা"},{"label":"সবগুলো","value":"all"}],"targetTaskId":"t1"}""",
            suggestions = """[{"kind":"TIME","label":"বিকেল ৫টা?"}]"""
        )
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, body))))
        val result = client(transport).chat(request()) as ProxyChatResult.Success
        val response = result.response
        assertEquals("v3", response.promptVersion)
        assertEquals("CANCEL_TASK", response.actions.single().type)
        assertEquals("t1", response.actions.single().targetTaskId)
        assertEquals(2, response.clarify!!.options.size)
        assertEquals("TIME", response.suggestions.single().kind)
        assertEquals(4, response.cap.remaining)
        assertTrue(response.cap.rewardedAvailable)
    }

    @Test
    fun `clarify option value accepts a 36-char UUID task id`() = runTest {
        val uuid = "123e4567-e89b-12d3-a456-426614174000"
        val body = successBody(
            actions = """[{"type":"CLARIFY","title":"মাকে কল","confidence":0.5}]""",
            clarify = """{"question":"কোনটা?","options":[{"label":"মাকে কল","value":"$uuid"}],"targetTaskId":null}"""
        )
        val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, body))))
        val result = client(transport).chat(request()) as ProxyChatResult.Success
        assertEquals(uuid, result.response.clarify!!.options.single().value)
    }

    @Test
    fun `response validation rejects what the proxy would never send`() = runTest {
        val badBodies = listOf(
            // unknown action type
            successBody(actions = """[{"type":"DELETE_ALL","title":"সব"}]"""),
            // blank title
            successBody(actions = """[{"type":"CREATE_TASK","title":"  "}]"""),
            // impossible date
            successBody(actions = """[{"type":"CREATE_TASK","title":"কাজ","date":"2026-02-30"}]"""),
            // target outside the context we sent
            successBody(actions = """[{"type":"CANCEL_TASK","title":"কাজ","targetTaskId":"nope"}]"""),
            // no actions
            successBody(actions = "[]"),
            // unknown language
            successBody(language = "fr"),
            // blank reply
            successBody(reply = ""),
            // not JSON at all
            "not json"
        )
        for (bad in badBodies) {
            val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(200, bad))))
            val result = client(transport).chat(request())
            assertEquals(
                "body should be rejected: $bad",
                ProxyErrorKind.INVALID_RESPONSE,
                (result as ProxyChatResult.Failure).kind
            )
        }
    }

    // ---- error mapping (§3.3) ----

    @Test
    fun `every error status maps to its kind, cap attached where sent`() = runTest {
        val cases = listOf(
            Triple(400, """{"error":"invalid_request"}""", ProxyErrorKind.INVALID_REQUEST),
            Triple(409, """{"error":"duplicate_request"}""", ProxyErrorKind.DUPLICATE),
            Triple(413, """{"error":"payload_too_large"}""", ProxyErrorKind.PAYLOAD_TOO_LARGE),
            Triple(
                429, """{"error":"cap_exceeded","cap":$capJson}""",
                ProxyErrorKind.CAP_EXCEEDED
            ),
            Triple(
                502, """{"error":"model_failed","cap":$capJson}""",
                ProxyErrorKind.MODEL_FAILED
            ),
            Triple(503, """{"error":"chat_unavailable"}""", ProxyErrorKind.CHAT_UNAVAILABLE),
            Triple(503, """{"error":"budget_exhausted"}""", ProxyErrorKind.BUDGET_EXHAUSTED)
        )
        for ((status, body, kind) in cases) {
            val transport = FakeTransport(ArrayDeque(listOf(ProxyHttpResponse(status, body))))
            val result = client(transport).chat(request()) as ProxyChatResult.Failure
            assertEquals("status $status", kind, result.kind)
            assertEquals("status $status must not retry", 1, transport.calls.size)
        }
        // cap_exceeded / model_failed carry the server snapshot.
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(429, """{"error":"cap_exceeded","cap":$capJson}""")
                )
            )
        )
        val failure = client(transport).chat(request()) as ProxyChatResult.Failure
        assertEquals(4, failure.cap!!.remaining)
    }

    // ---- retries ----

    @Test
    fun `401 force-refreshes once and resends the same requestId`() = runTest {
        val tokens = FakeTokenProvider()
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(401, """{"error":"unauthorized"}"""),
                    ProxyHttpResponse(200, successBody())
                )
            )
        )
        val result = client(transport, tokens).chat(request())
        assertTrue(result is ProxyChatResult.Success)
        assertEquals(1, tokens.refreshCalls)
        assertEquals(2, transport.calls.size)
        assertEquals("token-1", transport.calls[0].token)
        assertEquals("token-2", transport.calls[1].token)
        assertEquals(transport.calls[0].body, transport.calls[1].body)
    }

    @Test
    fun `401 after refresh is unauthorized, no second refresh`() = runTest {
        val tokens = FakeTokenProvider()
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(401, """{"error":"unauthorized"}"""),
                    ProxyHttpResponse(401, """{"error":"unauthorized"}""")
                )
            )
        )
        val result = client(transport, tokens).chat(request()) as ProxyChatResult.Failure
        assertEquals(ProxyErrorKind.UNAUTHORIZED, result.kind)
        assertEquals(1, tokens.refreshCalls)
        assertEquals(2, transport.calls.size)
    }

    @Test
    fun `no token means no call at all`() = runTest {
        val transport = FakeTransport(ArrayDeque())
        val result = client(transport, FakeTokenProvider(token = null)).chat(request())
        assertEquals(
            ProxyErrorKind.NO_TOKEN,
            (result as ProxyChatResult.Failure).kind
        )
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun `network error retries once with the same requestId`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    IOException("connection reset"),
                    ProxyHttpResponse(200, successBody())
                )
            )
        )
        val result = client(transport).chat(request())
        assertTrue(result is ProxyChatResult.Success)
        assertEquals(2, transport.calls.size)
        assertEquals(transport.calls[0].body, transport.calls[1].body)
    }

    @Test
    fun `network error twice is a network failure`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(listOf(IOException("down"), IOException("still down")))
        )
        val result = client(transport).chat(request()) as ProxyChatResult.Failure
        assertEquals(ProxyErrorKind.NETWORK, result.kind)
        assertEquals(2, transport.calls.size)
    }

    @Test
    fun `rate limit retries once after a delay, cap exceeded does not`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(429, """{"error":"rate_limited"}"""),
                    ProxyHttpResponse(200, successBody())
                )
            )
        )
        val result = client(transport).chat(request())
        assertTrue(result is ProxyChatResult.Success)
        assertEquals(2, transport.calls.size)
        assertEquals(transport.calls[0].body, transport.calls[1].body)
    }

    // ---- cap read ----

    @Test
    fun `fetchCap reads the server snapshot`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":$capJson}""")))
        )
        val result = client(transport).fetchCap() as ProxyCapResult.Success
        assertEquals(5, result.cap.freeLimit)
        assertEquals(4, result.cap.remaining)
        val call = transport.calls.single()
        assertEquals("GET", call.method)
        assertEquals("https://proxy.example/v1/cap", call.url)
    }

    @Test
    fun `fetchCap refreshes on 401 and rejects a malformed cap`() = runTest {
        val tokens = FakeTokenProvider()
        val transport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(401, """{"error":"unauthorized"}"""),
                    ProxyHttpResponse(200, """{"cap":$capJson}""")
                )
            )
        )
        assertTrue(client(transport, tokens).fetchCap() is ProxyCapResult.Success)
        assertEquals(1, tokens.refreshCalls)

        val badTransport = FakeTransport(
            ArrayDeque(listOf(ProxyHttpResponse(200, """{"cap":{"used":-1}}""")))
        )
        val bad = client(badTransport).fetchCap() as ProxyCapResult.Failure
        assertEquals(ProxyErrorKind.INVALID_RESPONSE, bad.kind)
    }

    // ---- rewarded claim (Batch 3 PR-3, §4.3) ----

    @Test
    fun `claim posts empty body and returns the cap`() = runTest {
        val transport = FakeTransport(
            ArrayDeque(listOf(ProxyHttpResponse(200, "{\"cap\":$capJson}")))
        )
        val result = client(transport).claimRewarded() as ProxyCapResult.Success
        assertEquals(4, result.cap.remaining)
        val call = transport.calls.single()
        assertEquals("POST", call.method)
        assertEquals("https://proxy.example/v1/rewarded/claim", call.url)
        assertEquals("{}", call.body)
    }

    @Test
    fun `claim 429 maps to its own kinds with cap and never retries`() = runTest {
        val limitTransport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(
                        429, "{\"error\":\"rewarded_limit\",\"cap\":$capJson}"
                    )
                )
            )
        )
        val limit = client(limitTransport).claimRewarded() as ProxyCapResult.Failure
        assertEquals(ProxyErrorKind.REWARDED_LIMIT, limit.kind)
        assertEquals(4, limit.cap?.remaining)
        assertEquals(1, limitTransport.calls.size)

        val soonTransport = FakeTransport(
            ArrayDeque(
                listOf(
                    ProxyHttpResponse(
                        429, "{\"error\":\"rewarded_too_soon\",\"cap\":$capJson}"
                    )
                )
            )
        )
        val soon = client(soonTransport).claimRewarded() as ProxyCapResult.Failure
        assertEquals(ProxyErrorKind.REWARDED_TOO_SOON, soon.kind)
        assertEquals(1, soonTransport.calls.size)
    }

    @Test
    fun `claim network error is not retried`() = runTest {
        val transport = FakeTransport(ArrayDeque(listOf(IOException("down"))))
        val result = client(transport).claimRewarded() as ProxyCapResult.Failure
        assertEquals(ProxyErrorKind.NETWORK, result.kind)
        assertEquals(1, transport.calls.size)
    }

    // ---- flag default ----

    @Test
    fun `chat engine v2 flag defaults off`() {
        assertFalse(RemoteConfigValues().chatEngineV2)
    }
}
