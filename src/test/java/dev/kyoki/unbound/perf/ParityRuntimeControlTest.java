package dev.kyoki.unbound.perf;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ParityRuntimeControlTest {
    @TempDir Path directory;

    @Test void staleForeignAndDuplicateGrantsCannotStartAnotherRequest() throws Exception {
        var control = new ParityRuntimeControl("unbound", directory, directory.resolve("raw.json"));
        assertFalse(control.acquire("normal", "cold", 8, 5, 0));
        String key = ParityRuntimeControl.key("normal", "cold", 8, 5, 0);
        var state = JsonParser.parseString(Files.readString(directory.resolve("state.json"))).getAsJsonObject();
        assertEquals("waiting", state.get("state").getAsString());
        assertEquals(key, state.get("key").getAsString());
        grant(key, 1, "foreign");
        assertFalse(control.acquire("normal", "cold", 8, 5, 0));
        grant(ParityRuntimeControl.key("normal", "cold", 8, 5, 1), 1, "test-nonce");
        assertFalse(control.acquire("normal", "cold", 8, 5, 0));
        grant(key, 1, "test-nonce");
        assertTrue(control.acquire("normal", "cold", 8, 5, 0));
        assertThrows(IllegalStateException.class, () -> control.acquire("normal", "cold", 8, 5, 1));
        assertThrows(IllegalStateException.class, () -> control.completed("normal", "cold", 8, 5, 1));
        control.completed("normal", "cold", 8, 5, 0);
        var ack = JsonParser.parseString(Files.readString(directory.resolve("ack.json"))).getAsJsonObject();
        assertEquals(key, ack.get("key").getAsString());
        assertEquals(1, ack.get("serial").getAsLong());
        assertFalse(control.acquire("normal", "cold", 8, 5, 0), "duplicate grant is not another measurement");
        assertFalse(control.acquire("normal", "cold", 8, 5, 1), "old grant cannot authorize the next coordinate");
        grant(ParityRuntimeControl.key("normal", "cold", 8, 5, 1), 2, "test-nonce");
        assertTrue(control.acquire("normal", "cold", 8, 5, 1));
        control.completed("normal", "cold", 8, 5, 1);
        assertFalse(Files.exists(directory.resolve("ack.json.tmp")), "ack is atomically published");
    }

    @Test void runtimeBoundaryParksBeforeFirstRequestAndAfterAckUntilANewerGrant() throws Exception {
        var control = new ParityRuntimeControl("vanilla", directory, directory.resolve("raw.json"), true);
        var executor = Executors.newSingleThreadExecutor();
        try {
            var admission = executor.submit(() -> control.acquire("normal", "cold", 8, 5, 0));
            awaitFile(directory.resolve("state.json"));
            assertFalse(admission.isDone(), "waiting publication must leave the render/server thread parked");
            grant(ParityRuntimeControl.key("normal", "cold", 8, 5, 0), 1, "test-nonce");
            assertTrue(admission.get(2, TimeUnit.SECONDS));
            var completion = executor.submit(() -> control.completed("normal", "cold", 8, 5, 0));
            awaitFile(directory.resolve("ack.json"));
            assertFalse(completion.isDone(), "an acknowledged thread cannot submit another frame or server tick");
            grant("finish", 2, "test-nonce");
            completion.get(2, TimeUnit.SECONDS);
        } finally { executor.shutdownNow(); }
    }

    private static void awaitFile(Path path) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!Files.exists(path) && System.nanoTime() < deadline) Thread.sleep(1);
        assertTrue(Files.exists(path), "protocol publication completed");
    }

    private void grant(String key, long serial, String nonce) throws Exception {
        var value = new JsonObject(); value.addProperty("key", key); value.addProperty("serial", serial); value.addProperty("nonce", nonce);
        Path temporary = directory.resolve("grant.json.tmp");
        Files.writeString(temporary, value.toString());
        Files.move(temporary, directory.resolve("grant.json"), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
