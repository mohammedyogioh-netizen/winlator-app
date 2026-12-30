package com.winlator;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.winlator.container.Container;
import com.winlator.container.ContainerManager;
import com.winlator.container.ShortcutCreator;
import com.winlator.core.FileUtils;
import com.winlator.xenvironment.RootFS;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public class SannyActivity extends Activity {
    private static final int PICK_ZIP = 100;
    private static final String NAME = "Sanny";
    private TextView status;
    private Button button;
    private boolean busy = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setPadding(32, 32, 32, 32);
        button = new Button(this);
        layout.addView(status);
        layout.addView(button);
        setContentView(layout);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy) refresh();
    }

    private void refresh() {
        button.setEnabled(true);
        if (RootFS.find(this).getVersion() <= 0) {
            status.setText("الخطوة 1: تثبيت ملفات النظام. انتظر حتى ينتهي ثم اضغط رجوع.");
            button.setText("تثبيت");
            button.setOnClickListener((v) -> startActivity(new Intent(this, MainActivity.class)));
            return;
        }
        Container container = findContainer(new ContainerManager(this));
        File exe = container != null ? findExe(installDir(container)) : null;
        if (exe == null) {
            status.setText("الخطوة 2: اختر ملف ZIP الذي يحتوي مجلد Sanny Builder كاملاً.");
            button.setText("اختيار Sanny.zip");
            button.setOnClickListener((v) -> pickZip());
        }
        else {
            status.setText("Sanny Builder جاهز.\nملفات الهاتف تظهر داخله في القرص E:");
            button.setText("تشغيل");
            button.setOnClickListener((v) -> launch(container, exe));
            if (getIntent().getBooleanExtra("auto", true)) {
                getIntent().putExtra("auto", false);
                launch(container, exe);
            }
        }
    }

    private void pickZip() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, PICK_ZIP);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_ZIP || resultCode != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        busy = true;
        button.setEnabled(false);
        status.setText("جارٍ التجهيز... لا تغلق التطبيق.");

        ContainerManager manager = new ContainerManager(this);
        Container container = findContainer(manager);
        if (container != null) {
            install(container, uri);
            return;
        }
        try {
            JSONObject json = new JSONObject();
            json.put("name", NAME);
            manager.createContainerAsync(json, (created) -> {
                if (created != null) install(created, uri);
                else fail("تعذر إنشاء الحاوية");
            });
        }
        catch (JSONException e) {
            fail(e.getMessage());
        }
    }

    private void install(Container container, Uri uri) {
        new Thread(() -> {
            try {
                File dir = installDir(container);
                FileUtils.delete(dir);
                unzip(uri, dir);
                if (findExe(dir) == null) throw new IOException("sanny.exe غير موجود داخل الملف");
                runOnUiThread(() -> {
                    busy = false;
                    refresh();
                });
            }
            catch (IOException e) {
                FileUtils.delete(installDir(container));
                runOnUiThread(() -> fail(e.getMessage()));
            }
        }).start();
    }

    private void unzip(Uri uri, File dir) throws IOException {
        String root = dir.getCanonicalPath() + File.separator;
        InputStream input = getContentResolver().openInputStream(uri);
        if (input == null) throw new IOException("تعذر فتح الملف");
        try (ZipInputStream zip = new ZipInputStream(input)) {
            byte[] buffer = new byte[65536];
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                File file = new File(dir, entry.getName());
                if (!file.getCanonicalPath().startsWith(root)) continue;
                if (entry.isDirectory()) {
                    file.mkdirs();
                    continue;
                }
                file.getParentFile().mkdirs();
                try (OutputStream output = new FileOutputStream(file)) {
                    int length;
                    while ((length = zip.read(buffer)) > 0) output.write(buffer, 0, length);
                }
            }
        }
    }

    private void launch(Container container, File exe) {
        String base = installDir(container).getPath();
        String dosPath = "C:\\" + NAME + exe.getPath().substring(base.length()).replace('/', '\\');
        File desktop = new File(container.getUserDir(), "Desktop");
        desktop.mkdirs();
        File shortcut = new File(desktop, NAME + ".desktop");
        if (!FileUtils.writeString(shortcut, ShortcutCreator.buildDesktopEntry(NAME, dosPath, null, null, null))) {
            fail("تعذر إنشاء الاختصار");
            return;
        }
        Intent intent = new Intent(this, XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", shortcut.getPath());
        startActivity(intent);
    }

    private Container findContainer(ContainerManager manager) {
        for (Container container : manager.getContainers()) {
            if (NAME.equals(container.getName())) return container;
        }
        return null;
    }

    private File installDir(Container container) {
        return new File(container.getRootDir(), ".wine/drive_c/" + NAME);
    }

    private File findExe(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File file : files) {
            if (file.isFile() && file.getName().equalsIgnoreCase("sanny.exe")) return file;
        }
        for (File file : files) {
            File found = file.isDirectory() ? findExe(file) : null;
            if (found != null) return found;
        }
        return null;
    }

    private void fail(String message) {
        busy = false;
        refresh();
        status.setText("خطأ: " + message);
    }
}
