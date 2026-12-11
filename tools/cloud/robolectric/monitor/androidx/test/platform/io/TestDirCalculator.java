package androidx.test.platform.io;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;

/** Java port of the Kotlin original (test harness only). */
public class TestDirCalculator {
    public File getOutputDir() {
        String d = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir");
        return d != null ? new File(d) : new File(root(), "additionalTestOutputDir");
    }

    public File getInputDir() {
        String d = InstrumentationRegistry.getArguments().getString("testInputDir");
        return d != null ? new File(d) : new File(root(), "testInputDir");
    }

    private File root() {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        return c.getExternalCacheDir() != null ? c.getExternalCacheDir() : c.getCacheDir();
    }
}
