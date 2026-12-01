package jp.kozika.setexp;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import dalvik.system.PathClassLoader;
import jp.kozika.setexp.targets.DexTargets;

/** APK fixture smoke test, invoked with app_process without installing either APK. */
public final class DiscoveryCheck {
    public static void main(String[] args) {
        try {
            System.load(args[0]);
            for (int i = 1; i < args.length; i++) {
                Map<String, String> errors = new LinkedHashMap<>();
                Properties targets = DexTargets.scan(args[i], errors);
                System.out.println(args[i] + ": " + targets);
                if (!errors.isEmpty()) throw new IllegalStateException(errors.toString());
                ClassLoader loader = new PathClassLoader(args[i], DiscoveryCheck.class.getClassLoader());
                validate(targets, loader);
                StringWriter out = new StringWriter();
                targets.store(out, "test");
                Properties restored = new Properties();
                restored.load(new StringReader(out.toString()));
                validate(restored, loader);
                restored.setProperty("zip.audio", targets.getProperty("zip.mime"));
                try {
                    new TargetBindings.Zip(restored, loader);
                    throw new AssertionError("Wrong field type was accepted");
                } catch (IllegalStateException expected) {
                    System.out.println("PASS: discovery, reflected signatures, cache serialization, invalid-field rejection");
                }
            }
            Map<String, String> errors = new LinkedHashMap<>();
            Properties empty = DexTargets.scan(System.getProperty("java.class.path"), errors);
            if (!empty.isEmpty() || errors.size() != 2) throw new AssertionError("Unrelated APK accepted");
            System.out.println("PASS: unrelated APK disables both screens");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace(System.out);
            System.exit(1);
        }
    }

    private static void validate(Properties targets, ClassLoader loader) throws Exception {
        TargetBindings.Capture capture = new TargetBindings.Capture(targets, loader);
        TargetBindings.Zip zip = new TargetBindings.Zip(targets, loader);
        System.out.println("Validated " + capture.deliver + ", " + zip.refresh
                + "; fields=" + zip.file + ", " + zip.mime + ", " + zip.audio
                + ", " + zip.dimensions + ", " + zip.context);
    }
}
