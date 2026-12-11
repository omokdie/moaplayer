package androidx.test.platform.app;

import android.app.Activity;
import android.app.AppComponentFactory;
import android.app.Application;
import android.content.Intent;
import android.os.Build;

/** Java port of the Kotlin original (test harness only). */
public final class AppComponentFactoryRegistry {
    private static volatile AppComponentFactory factory;

    private AppComponentFactoryRegistry() {}

    public static AppComponentFactory getAppComponentFactory() { return factory; }

    public static void setAppComponentFactory(AppComponentFactory f) { factory = f; }

    public static Application instantiateApplication(ClassLoader cl, String className) {
        AppComponentFactory f = factory;
        try {
            return Build.VERSION.SDK_INT >= 28 && f != null ? f.instantiateApplication(cl, className) : null;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static Activity instantiateActivity(ClassLoader cl, String className, Intent intent) {
        AppComponentFactory f = factory;
        try {
            return Build.VERSION.SDK_INT >= 28 && f != null ? f.instantiateActivity(cl, className, intent) : null;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static Activity instantiateActivity(ClassLoader cl, String className) {
        return instantiateActivity(cl, className, null);
    }
}
