import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordingFile;

/** Offline companion to check-bundle.py. Never package recordings or this reader with either plugin. */
public final class TickProfile {
    private record Tick(int sample, int number, long thread, Instant start, Instant end, double paper, long cpu) {
        boolean slow() {
            return paper > 50;
        }
    }

    private static long overlap(Instant start, Instant end, RecordedEvent event) {
        Instant from = start.isAfter(event.getStartTime()) ? start : event.getStartTime();
        Instant to = end.isBefore(event.getEndTime()) ? end : event.getEndTime();
        return from.isBefore(to) ? Duration.between(from, to).toNanos() : 0;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    private static MatchResult once(String log, String pattern) {
        var matches = Pattern.compile(pattern + "$", Pattern.MULTILINE).matcher(log).results().limit(2).toList();
        require(matches.size() == 1, "Expected one complete log entry matching " + pattern);
        return matches.getFirst();
    }

    private static List<Tick> read(Path file, boolean installed) throws IOException {
        List<Tick> ticks = new ArrayList<>();
        try (var recording = new RecordingFile(file)) {
            while (recording.hasMoreEvents()) {
                var e = recording.readEvent();
                String name = e.getEventType().getName();
                require(!name.equals("jdk.DataLoss"), "JFR reported lost data");
                if (!name.equals("sft.InventoryTick")) continue;
                require(e.getBoolean("installed") == installed, "Wrong Translation state in " + file);
                ticks.add(new Tick(e.getInt("sample"), e.getInt("number"), e.getThread().getJavaThreadId(),
                        e.getStartTime(), e.getEndTime(), e.getDouble("paperMillis"), e.getLong("cpuNanos")));
            }
        }
        ticks.sort(Comparator.comparing(Tick::start));
        require(!ticks.isEmpty(), "No inventory ticks in " + file);
        Tick first = ticks.getFirst();
        Instant previous = first.start;
        for (int i = 0; i < ticks.size(); i++) {
            Tick t = ticks.get(i);
            require(t.sample == i + 1 && t.number == first.number + i && t.thread == first.thread
                    && !t.start.isBefore(previous) && t.end.isAfter(t.start) && t.cpu >= 0
                    && t.paper > 0 && Double.isFinite(t.paper), "Invalid tick sequence at sample " + (i + 1));
            previous = t.end;
        }
        return ticks;
    }

    private static int verify(List<Tick> ticks, String log, boolean installed) {
        var group = once(log, "GROUP PASS translation=" + installed
                + " clients=8 contested=10 snapshots=([0-9]+) stacks=([0-9]+)");
        int frames = Integer.parseInt(group.group(1));
        int rounds = frames / 8;
        require(rounds >= 3600 && rounds <= 72000 && rounds % 1200 == 0 && frames == rounds * 8
                && ticks.size() >= rounds && Integer.parseInt(group.group(2)) == frames * 54, "Incomplete workload");
        var result = once(log, "WIRE ticks=([0-9]+) p95ms=([0-9.]+) p99ms=([0-9.]+)"
                + " elapsedMs=([0-9]+) maxms=([0-9.]+) over50ms=([0-9]+)");
        double[] times = ticks.stream().mapToDouble(Tick::paper).sorted().toArray();
        int n = times.length;
        require(n == Integer.parseInt(result.group(1))
                && times[(int) (n * 0.95)] == Double.parseDouble(result.group(2))
                && times[(int) (n * 0.99)] == Double.parseDouble(result.group(3))
                && times[n - 1] == Double.parseDouble(result.group(5))
                && ticks.stream().filter(Tick::slow).count() == Integer.parseInt(result.group(6)),
                "JFR and Paper tick summaries differ");
        // reportTicks runs on the main thread in the next tick, before its end hook.
        long elapsed = Long.parseLong(result.group(4));
        long span = Duration.between(ticks.getFirst().end, ticks.getLast().end).toMillis();
        require(elapsed >= rounds * 50L - 1000 && elapsed >= span - 10 && elapsed <= span + 1000,
                "JFR and Paper elapsed times differ");
        return rounds;
    }

    // Count only the innermost matching frame. InventoryView.write also encloses downstream encoding.
    private static boolean translation(RecordedEvent e, Map<String, Integer> locations) {
        var trace = e.getStackTrace();
        if (trace == null) return false;
        for (var frame : trace.getFrames()) {
            var method = frame.getMethod();
            String type = method.getType().getName();
            if (!type.startsWith("dev.albionmc.translation.")) continue;
            locations.merge(type + "." + method.getName() + ":" + frame.getLineNumber(), 1, Integer::sum);
            return true;
        }
        return false;
    }

    private static void report(Path file, List<Tick> ticks, boolean installed) throws IOException {
        Tick first = ticks.getFirst();
        Instant end = ticks.getLast().end;
        var slow = ticks.stream().filter(Tick::slow).toList();
        long[] pauses = new long[slow.size()];
        int[] hits = new int[slow.size()];
        int[] serverSamples = new int[slow.size()];
        int samples = 0, main = 0, translated = 0, translatedMain = 0;
        var locations = new TreeMap<String, Integer>();
        int pauseCount = 0;
        long totalPause = 0, longestPause = 0;
        try (var recording = new RecordingFile(file)) {
            while (recording.hasMoreEvents()) {
                var e = recording.readEvent();
                if (e.getEndTime().isBefore(first.start) || !e.getStartTime().isBefore(end)) continue;
                switch (e.getEventType().getName()) {
                    case "jdk.GCPhasePause" -> {
                        long pause = overlap(first.start, end, e);
                        pauseCount++;
                        totalPause += pause;
                        longestPause = Math.max(longestPause, pause);
                        for (int i = 0; i < slow.size(); i++) {
                            Tick t = slow.get(i);
                            pauses[i] += overlap(t.start, t.end, e);
                        }
                    }
                    case "jdk.ExecutionSample" -> {
                        samples++;
                        boolean hasFrame = translation(e, locations);
                        if (hasFrame) translated++;
                        if (e.getThread("sampledThread").getJavaThreadId() != first.thread) continue;
                        main++;
                        if (hasFrame) translatedMain++;
                        for (int i = 0; i < slow.size(); i++) {
                            Tick t = slow.get(i);
                            if (!e.getStartTime().isBefore(t.start) && e.getStartTime().isBefore(t.end)) {
                                serverSamples[i]++;
                                if (hasFrame) hits[i]++;
                                break;
                            }
                        }
                    }
                }
            }
        }
        require(main > 0, "Missing server execution samples");
        require(installed || translated == 0, "Translation frames in control");
        double[] cpu = ticks.stream().mapToDouble(t -> t.cpu / 1e6).sorted().toArray();
        System.out.printf(Locale.ROOT, "installed=%s ticks=%d CPUms p50=%.3f p95=%.3f p99=%.3f "
                        + "Translation frames in execution samples: server=%d/%d other=%d/%d%n",
                installed, ticks.size(), cpu[cpu.length / 2], cpu[(int) (cpu.length * .95)],
                cpu[(int) (cpu.length * .99)], translatedMain, main, translated - translatedMain, samples - main);
        System.out.printf(Locale.ROOT, "GC pauses=%d total_ms=%.3f longest_ms=%.3f%n",
                pauseCount, totalPause / 1e6, longestPause / 1e6);
        locations.forEach((frame, count) -> System.out.println(frame + " samples=" + count));
        System.out.println("sample Paper_ms hook_ms CPU_ms GC_overlap_ms server_Translation_samples");
        for (int i = 0; i < slow.size(); i++) {
            Tick t = slow.get(i);
            System.out.printf(Locale.ROOT, "%d %.3f %.3f %.3f %.3f %d/%d%n", t.sample, t.paper,
                    Duration.between(t.start, t.end).toNanos() / 1e6, t.cpu / 1e6, pauses[i] / 1e6,
                    hits[i], serverSamples[i]);
        }
    }

    public static void main(String[] args) throws IOException {
        require(args.length == 4, "Expected removed.jfr removed.log installed.jfr installed.log");
        Path control = Path.of(args[0]), installed = Path.of(args[2]);
        var off = read(control, false);
        var on = read(installed, true);
        require(verify(off, Files.readString(Path.of(args[1])), false)
                == verify(on, Files.readString(Path.of(args[3])), true), "Different workloads");
        report(control, off, false);
        report(installed, on, true);
    }
}
