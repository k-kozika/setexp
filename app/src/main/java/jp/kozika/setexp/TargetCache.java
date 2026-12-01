package jp.kozika.setexp;

import android.content.pm.ApplicationInfo;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import jp.kozika.setexp.targets.DexTargets;

final class TargetCache {
    static Properties resolve(ApplicationInfo app, ClassLoader loader, HookRegistrar log) throws Exception {
        String fingerprint = fingerprint(app);
        File cache = new File(app.dataDir, "code_cache/setexp-dex.properties");
        if (cache.isFile()) {
            try (FileInputStream in = new FileInputStream(cache)) {
                Properties p = new Properties();
                p.load(in);
                if (fingerprint.equals(p.getProperty("fingerprint"))) {
                    new TargetBindings.Capture(p, loader);
                    new TargetBindings.Zip(p, loader);
                    log.info("DexKit targets loaded from validated cache");
                    return p;
                }
            } catch (Exception e) {
                log.warn("Discarding invalid DexKit cache; rescanning", e);
            }
        }
        System.loadLibrary("dexkit");
        Map<String, String> errors = new LinkedHashMap<>();
        Properties p = DexTargets.scan(app.sourceDir, errors);
        for (Map.Entry<String, String> error : errors.entrySet()) {
            log.warn(error.getKey() + " target discovery disabled: " + error.getValue(), null);
        }
        if (errors.isEmpty()) {
            try {
                new TargetBindings.Capture(p, loader);
                new TargetBindings.Zip(p, loader);
            } catch (Exception e) {
                // Each screen performs its own validation again during hook installation.
                log.warn("Not caching targets that failed validation", e);
                return p;
            }
            p.setProperty("fingerprint", fingerprint);
            File temp = null;
            try {
                File directory = cache.getParentFile();
                if (!directory.isDirectory() && !directory.mkdirs()) throw new java.io.IOException("Cannot create cache directory");
                temp = File.createTempFile("setexp-dex-", ".tmp", directory);
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    p.store(out, "SetExp DexKit " + DexTargets.RULE_VERSION);
                }
                if (!temp.renameTo(cache)) throw new java.io.IOException("Cannot replace cache");
            } catch (Exception e) {
                log.warn("Could not save DexKit cache", e);
            } finally {
                if (temp != null) temp.delete();
            }
        }
        log.info("DexKit discovery: " + p);
        return p;
    }

    private static String fingerprint(ApplicationInfo app) throws Exception {
        StringBuilder key = new StringBuilder(DexTargets.RULE_VERSION);
        appendApk(key, app.sourceDir);
        if (app.splitSourceDirs != null) {
            for (String split : app.splitSourceDirs) appendApk(key, split);
        }
        return key.toString();
    }

    private static void appendApk(StringBuilder key, String path) throws Exception {
        File file = new File(path);
        key.append('|').append(path).append(':').append(file.length()).append(':').append(file.lastModified());
        try (ZipFile zip = new ZipFile(file)) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.getName().endsWith(".dex"))
                    key.append(':').append(entry.getName()).append(':').append(entry.getCrc());
            }
        }
    }
}
