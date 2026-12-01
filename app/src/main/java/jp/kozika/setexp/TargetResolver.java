package jp.kozika.setexp;

import android.content.Context;

import jp.kozika.setexp.targets.SetlogTarget;

final class TargetResolver {
    private final ClassLoader classLoader;

    TargetResolver(ClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    Class<?> findClass(String name) throws ClassNotFoundException {
        return Class.forName(name, false, classLoader);
    }

    ClassLoader classLoader() {
        return classLoader;
    }

    int id(Context context, String name) {
        return context.getResources().getIdentifier(
                name,
                "id",
                SetlogTarget.TARGET_PACKAGE
        );
    }
}
