from pathlib import Path
import re, shutil, zipfile

base = Path("engine")
app = base / "app"
main = app / "src/main"
java = main / "java/com/winlator"

# Reuse the exact upstream runtime payload rather than rebuilding Wine or Box64.
with zipfile.ZipFile("runtime.apk") as archive:
    for item in archive.infolist():
        if item.is_dir(): continue
        if item.filename.startswith("assets/"):
            output = main / item.filename
        elif item.filename.startswith("lib/arm64-v8a/"):
            output = main / "jniLibs" / item.filename.removeprefix("lib/")
        else: continue
        output.parent.mkdir(parents=True, exist_ok=True)
        with archive.open(item) as src, output.open("wb") as dst:
            shutil.copyfileobj(src, dst)
assert (main / "assets/rootfs.tzst").is_file(), "Missing upstream root filesystem"
assert (main / "assets/container_pattern.tzst").is_file(), "Missing upstream Wine prefix"
assert list((main / "jniLibs/arm64-v8a").glob("*.so")), "Missing native libraries"

def edit(path, old, new):
    text = path.read_text()
    if old not in text: raise RuntimeError(f"Upstream source changed: {path}: {old}")
    path.write_text(text.replace(old, new, 1))

gradle = app / "build.gradle"
s = gradle.read_text()
assert 'versionName "11.2"' in s, "Engine source/runtime version mismatch"
s = re.sub(r'    externalNativeBuild\s*\{\s*cmake\s*\{[^}]*\}\s*\}', '', s)
s = s.replace("minifyEnabled true", "minifyEnabled false")
s = s.replace("applicationId 'com.winlator'", "applicationId 'com.jane.wizard101'")
gradle.write_text(s)
# Keep namespace/JNI names intact, but give this application its own Android ID.
manifest = main / "AndroidManifest.xml"
edit(manifest, 'android:authorities="com.winlator.FileProvider"', 'android:authorities="com.jane.wizard101.FileProvider"')
for p in java.rglob("*.java"):
    t = p.read_text()
    if '"com.winlator.FileProvider"' in t:
        p.write_text(t.replace('"com.winlator.FileProvider"', '"com.jane.wizard101.FileProvider"'))

shutil.copyfile("wizard101-android/WizardBootstrap.java", java / "WizardBootstrap.java")
activity = java / "MainActivity.java"
edit(activity, '    private DrawerLayout drawerLayout;', '    private DrawerLayout drawerLayout;\n    private final WizardBootstrap wizard = new WizardBootstrap(this);\n    public void launchWizard() { wizard.launch(); }')
edit(activity, 'if (!requestAppPermissions()) RootFSInstaller.installIfNeeded(this);', 'if (!requestAppPermissions()) { RootFSInstaller.installIfNeeded(this); launchWizard(); }')
edit(activity, '                RootFSInstaller.installIfNeeded(this);\n', '                RootFSInstaller.installIfNeeded(this);\n                launchWizard();\n')
installer = java / "xenvironment/RootFSInstaller.java"
edit(installer, '            dialog.closeOnUiThread();', '            dialog.closeOnUiThread();\n            if (success) activity.runOnUiThread(activity::launchWizard);')
xserver = java / "XServerDisplayActivity.java"
edit(xserver, '        Intent intent = getIntent();\n        if (intent.hasExtra("exec_path")) {\n            AppUtils.RestartApplicationOptions', '        Intent intent = getIntent();\n        if (intent.getBooleanExtra("wizard_game", false)) {\n            ForegroundService.stopSession(this);\n            finishAndRemoveTask();\n            return;\n        }\n        if (intent.hasExtra("exec_path")) {\n            AppUtils.RestartApplicationOptions')
strings = main / "res/values/strings.xml"
s = strings.read_text()
s, n = re.subn(r'<string name="app_name">[^<]+</string>', '<string name="app_name">Wizard101 Pocket</string>', s)
assert n == 1
strings.write_text(s)
icon = main / "res/drawable/wizard_pocket.xml"
icon.write_text("""<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108">
<path android:fillColor="#171638" android:pathData="M0,0H108V108H0Z"/>
<path android:fillColor="#7963BA" android:pathData="M20,76L49,20Q57,13 61,25L84,76Z"/>
<path android:fillColor="#DDC775" android:pathData="M25,68H79L83,77H21Z"/>
<path android:fillColor="#F3E4A8" android:pathData="M55,34L58,43L68,43L60,49L63,59L55,53L47,59L50,49L42,43L52,43Z"/>
<path android:fillColor="#7963BA" android:pathData="M13,78Q54,68 95,78L95,87Q54,97 13,87Z"/>
</vector>""")
edit(manifest, 'android:icon="@mipmap/ic_launcher"', 'android:icon="@drawable/wizard_pocket"')
