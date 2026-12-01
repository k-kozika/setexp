package jp.kozika.setexp.targets;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.jf.dexlib2.DexFileFactory;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.MultiDexContainer;
import org.jf.dexlib2.iface.instruction.*;
import org.jf.dexlib2.iface.reference.*;
import org.luckypray.dexkit.DexKitBridge;
import org.luckypray.dexkit.query.FindMethod;
import org.luckypray.dexkit.query.matchers.MethodMatcher;
import org.luckypray.dexkit.result.MethodData;

/** Semantic anchors only: no obfuscated class, method, or field names. */
public final class DexTargets {
    public static final String RULE_VERSION = "2";

    public static Properties scan(String apk, Map<String, String> errors) throws IOException {
        Properties result = new Properties();
        try (DexKitBridge dex = DexKitBridge.create(apk)) {
            try {
                Properties capture = new Properties();
                String resultClass = model(dex, "CollectionCameraResult(uri=");
                MethodData deliver = one(dex, MethodMatcher.create().returnType("void")
                        .paramTypes(resultClass).usingEqStrings("cancelled", "result"));
                String owner = deliver.getClassName();
                capture.setProperty("capture.class", owner);
                capture.setProperty("capture.result", resultClass);
                capture.setProperty("capture.deliver", deliver.getMethodName());
                capture.setProperty("capture.inflate", inflate(dex, owner));
                result.putAll(capture);
            } catch (Exception e) {
                errors.put("capture", e.toString());
            }
            Properties zip = new Properties();
            try {
                MethodData save = one(dex, MethodMatcher.create().returnType("void")
                        .paramTypes("android.os.Bundle")
                        .usingEqStrings("captured_file", "captured_mime_type", "captured_has_audio")
                        .addInvoke(MethodMatcher.create().name("putBoolean")));
                String owner = save.getClassName();
                zip.setProperty("zip.class", owner);
                zip.setProperty("zip.inflate", inflate(dex, owner));
                String context = model(dex, "CaptureContext(timestampMs=");
                String size = model(dex, "ModelSize(width=");
                zip.setProperty("zip.context", context);
                zip.setProperty("zip.size", size);
                // The preview refresh reads the imported file and updates the caption editor.
                MethodData refresh = one(dex, MethodMatcher.create().declaredClass(owner)
                        .returnType("void").paramCount(0).usingEqStrings("rootView")
                        .addInvoke(MethodMatcher.create().name("setText").paramTypes("java.lang.CharSequence")));
                zip.setProperty("zip.refresh", refresh.getMethodName());
                Map<String, String> fields = savedFields(apk, owner, save.getMethodName());
                zip.setProperty("zip.mime", required(fields, "captured_mime_type"));
                zip.setProperty("zip.audio", required(fields, "captured_has_audio"));
                result.putAll(zip);
            } catch (Exception e) {
                errors.put("zip", e + "; resolved=" + zip);
            }
        }
        return result;
    }

    private static String required(Map<String, String> fields, String key) {
        String field = fields.get(key);
        if (field == null) throw new IllegalStateException("No direct saved field for " + key);
        return field;
    }

    private static String inflate(DexKitBridge dex, String owner) {
        String inflater = "android.view.LayoutInflater";
        String container = "android.view.ViewGroup";
        MethodMatcher matcher = MethodMatcher.create().declaredClass(owner).returnType("android.view.View");
        List<MethodData> matches = new ArrayList<>(dex.findMethod(
                FindMethod.create().matcher(matcher.paramTypes(inflater, container))));
        matches.addAll(dex.findMethod(
                FindMethod.create().matcher(matcher.paramTypes(inflater, container, "android.os.Bundle"))));
        if (matches.size() != 1) {
            throw new IllegalStateException("Expected one inflate method in " + owner + ", got " + matches);
        }
        return matches.get(0).getMethodName();
    }

    private static String model(DexKitBridge dex, String marker) {
        return one(dex, MethodMatcher.create().name("toString").paramCount(0)
                .returnType("java.lang.String").usingStrings(marker)).getClassName();
    }

    private static MethodData one(DexKitBridge dex, MethodMatcher matcher) {
        List<MethodData> matches = dex.findMethod(FindMethod.create().matcher(matcher));
        if (matches.size() != 1) throw new IllegalStateException("Expected one method, got " + matches);
        return matches.get(0);
    }

    // DexKit identifies the serializer; dexlib2 maps Bundle keys to the exact iget operands.
    // Stop register propagation at control-flow boundaries instead of guessing across branches.
    private static Map<String, String> savedFields(String apk, String owner, String methodName) throws IOException {
        MultiDexContainer<?> container = DexFileFactory.loadDexContainer(new File(apk), Opcodes.getDefault());
        for (String entry : container.getDexEntryNames()) {
            for (ClassDef cls : container.getEntry(entry).getDexFile().getClasses()) {
                if (!cls.getType().equals("L" + owner.replace('.', '/') + ";")) continue;
                for (Method method : cls.getMethods()) {
                    if (!method.getName().equals(methodName) || method.getParameterTypes().size() != 1
                            || !method.getParameterTypes().get(0).equals("Landroid/os/Bundle;")) continue;
                    Map<Integer, Object> registers = new HashMap<>();
                    Map<String, String> fields = new HashMap<>();
                    for (Instruction insn : method.getImplementation().getInstructions()) {
                        String op = insn.getOpcode().name;
                        Object value = null;
                        if (insn instanceof ReferenceInstruction) {
                            Reference ref = ((ReferenceInstruction) insn).getReference();
                            if (op.startsWith("const-string")) value = ((StringReference) ref).getString();
                            if (op.startsWith("iget")) value = ref;
                            if (ref instanceof MethodReference && insn instanceof FiveRegisterInstruction) {
                                MethodReference call = (MethodReference) ref;
                                FiveRegisterInstruction invoke = (FiveRegisterInstruction) insn;
                                if ((call.getDefiningClass().equals("Landroid/os/Bundle;")
                                        || call.getDefiningClass().equals("Landroid/os/BaseBundle;"))
                                        && (call.getName().equals("putString") || call.getName().equals("putBoolean"))) {
                                    Object key = registers.get(invoke.getRegisterD());
                                    Object field = registers.get(invoke.getRegisterE());
                                    if (key instanceof String && field instanceof FieldReference
                                            && ((FieldReference) field).getDefiningClass().equals(cls.getType())) {
                                        String previous = fields.put((String) key, ((FieldReference) field).getName());
                                        if (previous != null && !previous.equals(((FieldReference) field).getName()))
                                            throw new IllegalStateException("Ambiguous saved field: " + key);
                                    }
                                }
                            }
                        }
                        if (op.startsWith("move") && insn instanceof TwoRegisterInstruction)
                            value = registers.get(((TwoRegisterInstruction) insn).getRegisterB());
                        if (insn.getOpcode().setsRegister() && insn instanceof OneRegisterInstruction) {
                            int register = ((OneRegisterInstruction) insn).getRegisterA();
                            registers.remove(register);
                            if (value != null) registers.put(register, value);
                        }
                        if (op.startsWith("if-") || op.startsWith("goto") || op.contains("switch")) registers.clear();
                    }
                    return fields;
                }
            }
        }
        throw new IllegalStateException("Serializer not found: " + owner + "." + methodName);
    }

}
