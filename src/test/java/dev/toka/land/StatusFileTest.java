package dev.toka.land;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.Test;

public class StatusFileTest {
    @Test public void writesOnlyWhenSomethingChangedAndTheGapPassed() throws Exception {
        File dir = Files.createTempDirectory("status").toFile();
        var value = new int[]{1};
        var status = new StatusFile(new File(dir, "status.json"), "9.9.9", () -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("queue", value[0]);
            return m;
        }, 0L);
        assertTrue(status.flush(100_000L));
        String first = Files.readString(new File(dir, "status.json").toPath());
        assertTrue(first.contains("\"version\": \"9.9.9\""));
        assertTrue(first.contains("\"queue\": 1"));
        assertFalse("nothing changed", status.flush(200_000L));
        value[0] = 2;
        assertFalse("changed but inside the gap", status.flush(110_000L));
        assertTrue(status.flush(140_000L));
        assertTrue(Files.readString(new File(dir, "status.json").toPath()).contains("\"queue\": 2"));
    }

    @Test public void errorsAndLastWorkAreReported() throws Exception {
        File dir = Files.createTempDirectory("status").toFile();
        var status = new StatusFile(new File(dir, "status.json"), "1", Map::of, 0L);
        status.error();
        status.error();
        status.work("scan");
        assertEquals(2, status.errors());
        assertTrue(status.flush(50_000L));
        String text = Files.readString(new File(dir, "status.json").toPath());
        assertTrue(text.contains("\"errors\": 2"));
        assertTrue(text.contains("\"lastWork\": \"scan\""));
    }

    @Test public void aBrokenFieldSupplierDoesNotStopTheFile() throws Exception {
        File dir = Files.createTempDirectory("status").toFile();
        var status = new StatusFile(new File(dir, "status.json"), "1", () -> { throw new IllegalStateException("x"); }, 0L);
        assertTrue(status.flush(50_000L));
        assertTrue(Files.readString(new File(dir, "status.json").toPath()).contains("fieldsError"));
    }
}
