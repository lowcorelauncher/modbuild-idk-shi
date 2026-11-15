package dev.lowcore.cosmetic;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class SystemFilePicker {
    private SystemFilePicker() {
    }

    public static File pickImage(String title, File initialDir) {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        try {
            if (os.contains("win")) {
                return pickWindows(title, initialDir);
            }
            if (os.contains("mac") || os.contains("darwin")) {
                return pickMac(title);
            }
            return pickLinux(title, initialDir);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File pickWindows(String title, File initialDir) throws Exception {
        String safeTitle = (title == null ? "Select Image" : title).replace("'", "''");
        String init = initialDir != null && initialDir.isDirectory()
                ? initialDir.getAbsolutePath().replace("'", "''")
                : "";
        String script = "Add-Type -AssemblyName System.Windows.Forms;"
                + "$d = New-Object System.Windows.Forms.OpenFileDialog;"
                + "$d.Title = '" + safeTitle + "';"
                + (init.isEmpty() ? "" : "$d.InitialDirectory = '" + init + "';")
                + "$d.Filter = 'Images (*.png;*.gif;*.jpg;*.jpeg)|*.png;*.gif;*.jpg;*.jpeg|All files (*.*)|*.*';"
                + "$d.CheckFileExists = $true;$d.Multiselect = $false;"
                + "if ($d.ShowDialog() -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::Out.Write($d.FileName) }";

        String result = runCommand("powershell.exe", "-NoProfile", "-NonInteractive", "-STA", "-WindowStyle", "Hidden", "-Command", script);
        if (result == null || result.isBlank()) {
            result = runCommand("pwsh.exe", "-NoProfile", "-NonInteractive", "-STA", "-WindowStyle", "Hidden", "-Command", script);
        }
        return validFile(result);
    }

    private static File pickMac(String title) throws Exception {
        String safeTitle = (title == null ? "Select Image" : title).replace("\\", "\\\\").replace("\"", "\\\"");
        String script = "POSIX path of (choose file with prompt \"" + safeTitle + "\" of type {\"png\",\"gif\",\"jpg\",\"jpeg\"})";
        return validFile(runCommand("osascript", "-e", script));
    }

    private static File pickLinux(String title, File initialDir) throws Exception {
        String safeTitle = title == null ? "Select Image" : title;
        String zenity = runCommand("zenity", "--file-selection", "--title=" + safeTitle,
                "--file-filter=Images | *.png *.gif *.jpg *.jpeg");
        if (zenity != null && !zenity.isBlank()) return validFile(zenity);
        String dirArg = initialDir != null ? initialDir.getAbsolutePath() : ".";
        String kdialog = runCommand("kdialog", "--getopenfilename", dirArg, "Images (*.png *.gif *.jpg *.jpeg)");
        return validFile(kdialog);
    }

    private static String runCommand(String... cmd) {
        try {
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            boolean done = p.waitFor(60, TimeUnit.SECONDS);
            if (!done) {
                p.destroyForcibly();
                return null;
            }
            if (p.exitValue() != 0) return null;
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line = br.readLine();
                return line == null ? null : line.replace("\uFEFF", "").trim();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static File validFile(String path) {
        if (path == null || path.isBlank()) return null;
        File f = new File(path.trim());
        return f.isFile() ? f : null;
    }
}
