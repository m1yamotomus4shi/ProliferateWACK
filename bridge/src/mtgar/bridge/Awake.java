// Proliferate fork: keeps the host's computer awake while a room is open. GPL-3.0-or-later; see NOTICE.md.
package mtgar.bridge;

import java.util.List;

/**
 * A sleeping PC ends everyone's game. Windows: a small PowerShell helper holds a "system required" request
 * (SetThreadExecutionState) until it is stopped or this process is gone. Mac: caffeinate does the same. The screen may
 * still turn off. Only automatic sleep is held off: closing a laptop's lid or choosing Sleep still sleeps.
 */
final class Awake {
    private Awake() {}

    private static Process helper;

    static synchronized void start() {
        if (helper != null && helper.isAlive()) return;
        String os = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT);
        try {
        long me = ProcessHandle.current().pid();   // (Android has no ProcessHandle: caught below)
        List<String> cmd;
        if (os.contains("win")) {
            // 0x80000001 = ES_CONTINUOUS | ES_SYSTEM_REQUIRED
            String script = "$k = Add-Type -PassThru -Name Awake -Namespace Proliferate -MemberDefinition "
                    + "'[DllImport(\\\"kernel32.dll\\\")] public static extern uint SetThreadExecutionState(uint flags);'; "
                    + "if ($k::SetThreadExecutionState([uint32]'0x80000001') -ne 0) { 'awake' }; "
                    + "Wait-Process -Id " + me;
            cmd = List.of("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script);
        } else if (os.contains("mac")) {
            cmd = List.of("caffeinate", "-i", "-w", String.valueOf(me));
        } else {
            return;
        }
            ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
            pb.redirectOutput(Boolean.getBoolean("proliferate.awake.log") ? ProcessBuilder.Redirect.INHERIT : ProcessBuilder.Redirect.DISCARD);
            helper = pb.start();
        } catch (Exception | LinkageError e) {
            System.err.println("Online: could not keep this computer awake: " + e.getMessage());
        }
    }

    static synchronized void stop() {
        if (helper != null) helper.destroy();
        helper = null;
    }

    static synchronized boolean running() {
        return helper != null && helper.isAlive();
    }
}
