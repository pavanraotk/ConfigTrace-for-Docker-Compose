package io.github.pavanraotk.configtrace.compose.intellij;

import com.intellij.openapi.util.SystemInfo;
import com.intellij.openapi.util.io.FileUtil;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import junit.framework.TestCase;

public class LocalFilesTest extends TestCase {

    private Path dir;

    @Override
    protected void setUp() throws Exception {
        dir = FileUtil.createTempDirectory("local", null).toPath();
    }

    public void testFindsOnlyExecutablesInAbsoluteFolders() throws Exception {
        String name = SystemInfo.isWindows ? "tool.exe" : "tool";
        Path plain = Files.createDirectory(dir.resolve("plain"));
        Path real = Files.createDirectory(dir.resolve("real"));
        Files.writeString(real.resolve(name), "");
        assertTrue(real.resolve(name).toFile().setExecutable(true));
        if (!SystemInfo.isWindows) {
            Files.writeString(plain.resolve(name), "");
        }
        String path = String.join(File.pathSeparator, "", ".", plain.toString(), real.toString());
        assertEquals(Optional.of(real.resolve(name)), LocalFiles.findExecutable("tool", Map.of("PATH", path)));
        assertEquals(Optional.empty(), LocalFiles.findExecutable("tool", Map.of("PATH", ".")));
        assertEquals(Optional.empty(), LocalFiles.findExecutable("tool", Map.of()));
    }

    public void testReadsOnlyRegularFiles() throws Exception {
        assertEquals(Optional.of("x"), LocalFiles.read(Files.writeString(dir.resolve("a"), "x")));
        assertEquals(Optional.empty(), LocalFiles.read(dir));
        assertEquals(Optional.empty(), LocalFiles.read(dir.resolve("missing")));
    }
}
