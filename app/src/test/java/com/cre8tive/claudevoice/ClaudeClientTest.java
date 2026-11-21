package com.cre8tive.claudevoice;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Runs the real client against a local fake of the Claude Messages API. */
public class ClaudeClientTest {
    private ServerSocket server;
    private String base;
    private volatile int status = 200;
    private volatile String reply = "";
    private volatile JSONObject seenBody;
    private volatile String seenKey, seenVersion;

    private static final class FakeSettings implements ClaudeClient.Settings {
        String key = "sk-ant-test", model = ClaudeClient.HAIKU, style = "", dict = "";
        public String apiKey() { return key; }
        public String model() { return model; }
        public String style() { return style; }
        public String dictionary() { return dict; }
    }

    private static String sse(String... events) throws Exception {
        StringBuilder b = new StringBuilder();
        for (String e : events) {
            String type = new JSONObject(e).getString("type");
            b.append("event: ").append(type).append("\ndata: ").append(e).append("\n\n");
        }
        return b.toString();
    }

    private static String delta(String text) throws Exception {
        return new JSONObject().put("type", "content_block_delta").put("index", 0)
                .put("delta", new JSONObject().put("type", "text_delta").put("text", text)).toString();
    }

    private static final String START = "{\"type\":\"message_start\",\"message\":{\"id\":\"msg_1\",\"content\":[]}}";
    private static final String STOP = "{\"type\":\"message_stop\"}";
    private static String end(String reason) {
        return "{\"type\":\"message_delta\",\"delta\":{\"stop_reason\":\"" + reason + "\"},\"usage\":{\"output_tokens\":5}}";
    }

    @Before public void start() throws Exception {
        server = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        base = "http://127.0.0.1:" + server.getLocalPort();
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket sock = server.accept()) { handle(sock); } catch (Exception ignored) {}
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** Minimal HTTP/1.1: read one request, send one response, close. */
    private void handle(Socket sock) throws Exception {
        InputStream in = sock.getInputStream();
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int c, run = 0;
        while (run < 4 && (c = in.read()) >= 0) {
            head.write(c);
            run = (c == '\r' || c == '\n') ? run + 1 : 0;
        }
        int length = 0;
        for (String line : head.toString("UTF-8").split("\r\n")) {
            int i = line.indexOf(':');
            if (i < 0) continue;
            String name = line.substring(0, i).trim().toLowerCase(), value = line.substring(i + 1).trim();
            if (name.equals("x-api-key")) seenKey = value;
            if (name.equals("anthropic-version")) seenVersion = value;
            if (name.equals("content-length")) length = Integer.parseInt(value);
        }
        byte[] body = new byte[length];
        int off = 0;
        while (off < length) { int n = in.read(body, off, length - off); if (n < 0) break; off += n; }
        if (length > 0) seenBody = new JSONObject(new String(body, StandardCharsets.UTF_8));

        byte[] out = reply.getBytes(StandardCharsets.UTF_8);
        String headers = "HTTP/1.1 " + status + (status == 200 ? " OK" : " Error") + "\r\n"
                + "content-type: " + (status == 200 ? "text/event-stream" : "application/json") + "\r\n"
                + "content-length: " + out.length + "\r\nconnection: close\r\n\r\n";
        OutputStream os = sock.getOutputStream();
        os.write(headers.getBytes(StandardCharsets.UTF_8));
        os.write(out);
        os.flush();
    }

    @After public void stop() throws Exception { server.close(); }

    @Test public void streamsCleanedTextAndSendsTheRightRequest() throws Exception {
        reply = sse(START,
                "{\"type\":\"content_block_start\",\"index\":0,\"content_block\":{\"type\":\"text\",\"text\":\"\"}}",
                delta("Meet me "), delta("at 4."), "{\"type\":\"content_block_stop\",\"index\":0}", end("end_turn"), STOP);
        FakeSettings s = new FakeSettings();
        s.style = "casual";
        s.dict = "Baha Mar";
        List<String> seen = new ArrayList<>();
        String out = new ClaudeClient(s, base).cleanUp("um meet me at 3 no 4", "com.whatsapp", "Hey. ", seen::add);

        assertEquals("Meet me at 4.", out);
        assertEquals(2, seen.size());
        assertEquals("Meet me", seen.get(0));
        assertEquals("Meet me at 4.", seen.get(1));
        assertEquals("sk-ant-test", seenKey);
        assertEquals("2023-06-01", seenVersion);
        assertEquals("claude-haiku-5-5", seenBody.getString("model"));
        assertTrue(seenBody.getBoolean("stream"));
        assertEquals("disabled", seenBody.getJSONObject("thinking").getString("type"));
        assertEquals("low", seenBody.getJSONObject("output_config").getString("effort"));
        assertFalse(seenBody.has("temperature"));
        String user = seenBody.getJSONArray("messages").getJSONObject(0).getString("content");
        assertTrue(user.contains("<transcript>um meet me at 3 no 4</transcript>"));
        assertTrue(user.contains("<app>com.whatsapp</app>"));
        assertTrue(user.contains("<style_notes>casual</style_notes>"));
        assertTrue(user.contains("<spell_these_correctly>Baha Mar</spell_these_correctly>"));
        assertTrue(user.contains("<text_before_cursor>Hey. </text_before_cursor>"));
    }

    @Test public void sonnetDoesNotSendDisabledThinkingAndSkipsThinkingBlocks() throws Exception {
        reply = sse(START,
                "{\"type\":\"content_block_delta\",\"index\":0,\"delta\":{\"type\":\"thinking_delta\",\"thinking\":\"hmm\"}}",
                delta("Kind regards."), end("end_turn"), STOP);
        FakeSettings s = new FakeSettings();
        s.model = ClaudeClient.SONNET;
        String out = new ClaudeClient(s, base).edit("bye", "make it formal", "", null);
        assertEquals("Kind regards.", out);
        assertFalse(seenBody.has("thinking"));
        String user = seenBody.getJSONArray("messages").getJSONObject(0).getString("content");
        assertTrue(user.contains("<selected_text>bye</selected_text>"));
        assertTrue(user.contains("<spoken_instruction>make it formal</spoken_instruction>"));
    }

    @Test public void refusalBecomesAnError() throws Exception {
        reply = sse(START, end("refusal"), STOP);
        expectError("declined", () -> new ClaudeClient(new FakeSettings(), base).cleanUp("x", "", "", null));
    }

    @Test public void midStreamErrorBecomesAnError() throws Exception {
        reply = sse(START, delta("Half"),
                "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}");
        expectError("Overloaded", () -> new ClaudeClient(new FakeSettings(), base).cleanUp("x", "", "", null));
    }

    @Test public void badKeyShowsTheApiMessage() throws Exception {
        status = 401;
        reply = "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}";
        expectError("401: invalid x-api-key", () -> new ClaudeClient(new FakeSettings(), base).test());
    }

    @Test public void missingKeyNeverCallsTheServer() throws Exception {
        FakeSettings s = new FakeSettings();
        s.key = "";
        expectError("Add your Claude API key", () -> new ClaudeClient(s, base).test());
        assertEquals(null, seenBody);
    }

    @Test public void emptyReplyIsAnError() throws Exception {
        reply = sse(START, end("end_turn"), STOP);
        expectError("no text", () -> new ClaudeClient(new FakeSettings(), base).cleanUp("x", "", "", null));
    }

    private interface Call { void run() throws Exception; }

    private static void expectError(String contains, Call c) {
        try { c.run(); fail("expected an error"); }
        catch (Exception e) { assertTrue(e.getMessage(), e.getMessage().contains(contains)); }
    }
}
