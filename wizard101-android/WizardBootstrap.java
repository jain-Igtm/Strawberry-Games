package com.winlator;

import android.app.AlertDialog;
import android.content.Intent;
import android.widget.Toast;
import androidx.preference.PreferenceManager;
import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.xenvironment.RootFS;
import com.winlator.xenvironment.RootFSInstaller;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.concurrent.Executors;

final class WizardBootstrap {
    private final MainActivity activity;
    private boolean busy;
    private static final String NAME = "Wizard101";
    private static final String INSTALLER = "https://akamai.wizard101.com/InstallWizard101.exe";
    WizardBootstrap(MainActivity activity) { this.activity = activity; }

    void launch() {
        if (busy || activity.isFinishing()) return;
        RootFS root = RootFS.find(activity);
        if (!root.isValid() || root.getVersion() < RootFSInstaller.LATEST_VERSION) return;
        busy = true;
        ContainerManager manager = new ContainerManager(activity);
        Container found = null;
        for (Container c : manager.getContainers()) if (NAME.equals(c.getName())) { found = c; break; }
        if (found != null) { prepare(found); return; }
        try {
            JSONObject data = new JSONObject();
            data.put("name", NAME);
            data.put("screenSize", "960x540");
            data.put("graphicsDriver", "vortek,virgl");
            data.put("dxwrapper", "wined3d");
            data.put("wincomponents", Container.FALLBACK_WINCOMPONENTS);
            activity.preloaderDialog.show(com.winlator.R.string.loading);
            manager.createContainerAsync(data, c -> {
                activity.preloaderDialog.close();
                if (c == null) fail("Could not create the game environment. Check free storage.");
                else prepare(c);
            });
        } catch (Exception e) { fail(e.toString()); }
    }

    private File findGame(File root, int depth) {
        if (depth < 0 || !root.isDirectory()) return null;
        File[] children = root.listFiles();
        if (children == null) return null;
        for (File f : children) {
            if (f.isFile() && f.getName().equalsIgnoreCase("Wizard101.exe")) return f;
        }
        for (File f : children) {
            if (!f.isDirectory() || f.getName().equalsIgnoreCase("windows")) continue;
            File found = findGame(f, depth - 1);
            if (found != null) return found;
        }
        return null;
    }

    private void prepare(Container c) {
        File drive = new File(c.getRootDir(), ".wine/drive_c");
        File game = findGame(drive, 7);
        if (game != null) { run(c, game); return; }
        if (activity.getIntent().hasExtra("start_path")) {
            busy = false;
            new AlertDialog.Builder(activity).setTitle("Wizard101 setup")
                .setMessage("The game launcher was not found after setup. Retry the official installer?")
                .setPositiveButton("Retry", (d,w) -> { activity.getIntent().removeExtra("start_path"); launch(); })
                .setNegativeButton("Exit", (d,w) -> activity.finish()).show();
            return;
        }
        activity.preloaderDialog.show(com.winlator.R.string.loading);
        Executors.newSingleThreadExecutor().execute(() -> {
            File folder = new File(drive, "WizardSetup");
            File installer = new File(folder, "InstallWizard101.exe");
            File partial = new File(folder, "InstallWizard101.part");
            try {
                if (!folder.isDirectory() && !folder.mkdirs()) throw new java.io.IOException("Cannot create setup directory");
                if (!installer.isFile()) {
                    HttpsURLConnection conn = (HttpsURLConnection)new URL(INSTALLER).openConnection();
                    conn.setConnectTimeout(30000); conn.setReadTimeout(60000);
                    try {
                        if (conn.getResponseCode() != 200) throw new java.io.IOException("Download HTTP "+conn.getResponseCode());
                        try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(partial)) {
                            byte[] buffer = new byte[65536]; int n; long total=0;
                            while ((n=in.read(buffer)) != -1) {
                                total += n;
                                if (total > 512L*1024*1024) throw new java.io.IOException("Unexpected installer size");
                                out.write(buffer,0,n);
                            }
                        }
                        try (java.io.RandomAccessFile check = new java.io.RandomAccessFile(partial,"r")) {
                            if (check.length()<1024 || check.read()!=77 || check.read()!=90) throw new java.io.IOException("Invalid Windows installer");
                        }
                        if (!partial.renameTo(installer)) throw new java.io.IOException("Cannot save installer");
                    } finally { conn.disconnect(); }
                }
                activity.runOnUiThread(() -> { activity.preloaderDialog.close(); run(c,installer); });
            } catch (Exception e) {
                partial.delete();
                activity.runOnUiThread(() -> { activity.preloaderDialog.close(); fail("Setup download failed: "+e.getMessage()); });
            }
        });
    }

    private void run(Container c, File exe) {
        PreferenceManager.getDefaultSharedPreferences(activity).edit().putBoolean("move_cursor_to_touchpoint",true).apply();
        Intent i = new Intent(activity,XServerDisplayActivity.class);
        i.putExtra("container_id", c.id);
        i.putExtra("exec_path",exe.getAbsolutePath());
        i.putExtra("wizard_game", !exe.getName().equalsIgnoreCase("InstallWizard101.exe"));
        activity.startActivity(i);
        activity.finish();
    }
    private void fail(String message) {
        busy=false;
        if (activity.isFinishing()) return;
        new AlertDialog.Builder(activity).setTitle("Wizard101").setMessage(message)
            .setPositiveButton("Retry",(d,w)->launch()).setNegativeButton("Exit",(d,w)->activity.finish()).show();
    }
}
