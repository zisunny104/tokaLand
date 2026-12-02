package dev.toka.land;

import cn.nukkit.plugin.PluginBase;
import com.google.gson.GsonBuilder;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * The read-only state file plugins/&lt;plugin&gt;/status.json for the administrator: version, start time, error count, last job and
 * whatever the plugin adds. It is written at most every {@value #MIN_GAP_MS} ms and only when something other than the clock changed,
 * so it costs nothing on the main thread.
 */
final class StatusFile {
    static final long MIN_GAP_MS = 30_000L;

    private final File file;
    private final String version;
    private final Supplier<Map<String, Object>> fields;
    private final long startedAt;
    private final AtomicInteger errors = new AtomicInteger();
    private volatile String lastWork = "";
    private volatile String lastWorkAt = "";
    private String written = "";
    private long writtenAt = -1;

    StatusFile(File file, String version, Supplier<Map<String, Object>> fields, long nowMillis) {
        this.file = file;
        this.version = version;
        this.fields = fields;
        this.startedAt = nowMillis;
    }

    /** Writes every 30 seconds on the main thread's timer (600 ticks); the first write comes after the first interval. */
    static StatusFile start(PluginBase plugin, Supplier<Map<String, Object>> fields) {
        var status = new StatusFile(new File(plugin.getDataFolder(), "status.json"), plugin.getDescription().getVersion(), fields, System.currentTimeMillis());
        plugin.getServer().getScheduler().scheduleRepeatingTask(plugin, () -> status.flush(System.currentTimeMillis()), 600);
        return status;
    }

    /** Counts a failure somebody caught. */
    void error() {
        errors.incrementAndGet();
    }

    /** Remembers the most recent job, for example a command word. */
    void work(String what) {
        lastWork = what == null ? "" : what;
        lastWorkAt = Instant.now().toString();
    }

    int errors() {
        return errors.get();
    }

    /** Writes the file when the content changed and the gap has passed; returns whether it did. */
    boolean flush(long nowMillis) {
        if (writtenAt >= 0 && nowMillis - writtenAt < MIN_GAP_MS) return false;
        var body = new LinkedHashMap<String, Object>();
        body.put("version", version);
        body.put("started", Instant.ofEpochMilli(startedAt).toString());
        body.put("errors", errors.get());
        body.put("lastWork", lastWork);
        body.put("lastWorkAt", lastWorkAt);
        try {
            body.putAll(fields.get());
        } catch (RuntimeException broken) {
            errors.incrementAndGet();
            body.put("fieldsError", String.valueOf(broken.getMessage()));
        }
        var gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        String compare = gson.toJson(body);
        if (compare.equals(written)) return false;
        body.put("updated", Instant.ofEpochMilli(nowMillis).toString());
        body.put("uptimeSeconds", (nowMillis - startedAt) / 1000);
        try {
            File temp = new File(file.getParentFile(), "status.json.tmp");
            Files.writeString(temp.toPath(), gson.toJson(body), StandardCharsets.UTF_8);
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failed) {
            errors.incrementAndGet();
            return false;
        }
        written = compare;
        writtenAt = nowMillis;
        return true;
    }
}
