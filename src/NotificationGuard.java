import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.*;
import java.util.concurrent.*;
import java.util.prefs.Preferences;

/**
 * Mutes notifications of user-selected apps during WORK sessions and restores
 * them afterwards. Banking / payment / subscription apps are never touched.
 */
public class NotificationGuard {

    private static final String BASE =
            "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Notifications\\Settings";

    private static final String[] PROTECTED = {
            "bank", "sbi", "hdfc", "icici", "axis", "kotak", "upi", "paytm",
            "gpay", "phonepe", "pay", "wallet", "subscription", "billing"
    };

    private final Preferences prefs = Preferences.userNodeForPackage(NotificationGuard.class);
    private final ExecutorService exec = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NotificationGuard");
        t.setDaemon(true);
        return t;
    });

    private Set<String> selected = new LinkedHashSet<>();
    private final Set<String> mutedByUs = new LinkedHashSet<>();
    private boolean active = false;

    public NotificationGuard() {
        selected.addAll(split(prefs.get("selected", "")));

        // App force-kill aagi notification mute la nindrundha, ippo restore
        for (String id : split(prefs.get("mutedApps", ""))) {
            write(id, 1);
        }
        save("mutedApps", Collections.emptyList());

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            exec.shutdown();
            try { exec.awaitTermination(3, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            restoreNow();
        }, "NotificationGuard-Shutdown"));
    }

    // ---------- public API ----------

    public void mute()    { submit(this::muteNow); }
    public void restore() { submit(this::restoreNow); }

    public synchronized Set<String> getSelected() {
        return new LinkedHashSet<>(selected);
    }

    public synchronized void setSelected(Set<String> ids) {
        restoreNow();                       // old selection first restore
        selected = new LinkedHashSet<>(ids);
        save("selected", selected);
    }

    /** Windows la notification settings irukkura apps oda IDs. */
    public static List<String> listApps() {
        List<String> ids = new ArrayList<>();
        for (String line : reg("query", BASE)) {
            int i = line.indexOf("\\Settings\\");
            if (i < 0) continue;
            String id = line.substring(i + 10).trim();
            if (id.isEmpty() || id.startsWith("Windows.SystemToast")
                    || id.startsWith("Microsoft.Windows") || isProtected(id)) continue;
            ids.add(id);
        }
        Collections.sort(ids);
        return ids;
    }

    // ---------- internal ----------

    private synchronized void muteNow() {
        if (active) return;
        for (String id : selected) {
            if (isProtected(id)) continue;
            if (isEnabled(id)) {            // already OFF aa irundha thodamaattom
                write(id, 0);
                mutedByUs.add(id);
            }
        }
        save("mutedApps", mutedByUs);
        active = true;
    }

    private synchronized void restoreNow() {
        if (!active) return;
        for (String id : mutedByUs) write(id, 1);
        mutedByUs.clear();
        save("mutedApps", mutedByUs);
        active = false;
    }

    private void submit(Runnable r) {
        try { exec.submit(r); } catch (RejectedExecutionException ignored) {}
    }

    private static boolean isProtected(String id) {
        String s = id.toLowerCase();
        for (String k : PROTECTED) if (s.contains(k)) return true;
        return false;
    }

    private static boolean isEnabled(String id) {
        for (String line : reg("query", BASE + "\\" + id, "/v", "Enabled")) {
            if (line.contains("REG_DWORD")) return !line.trim().endsWith("0x0");
        }
        return true; // value illa = default ON
    }

    private static void write(String id, int value) {
        reg("add", BASE + "\\" + id, "/v", "Enabled", "/t", "REG_DWORD",
                "/d", String.valueOf(value), "/f");
    }

    private static List<String> reg(String... args) {
        List<String> lines = new ArrayList<>();
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add("reg");
            cmd.addAll(Arrays.asList(args));
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) lines.add(line);
            }
            p.waitFor();
        } catch (Exception e) {
            System.err.println("NotificationGuard: " + e.getMessage());
        }
        return lines;
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        for (String p : s.split("\\|")) if (!p.isEmpty()) out.add(p);
        return out;
    }

    private void save(String key, Collection<String> values) {
        try {
            prefs.put(key, String.join("|", values));
            prefs.flush();
        } catch (Exception ignored) {}
    }
}