package com.jsoizo.komutant.process;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledOnOs(OS.WINDOWS)
class WindowsTestJobTest {
    @Test
    void stopsOnlyTheSelectedJobAfterTheTestProcessExits(@TempDir Path directory) throws Exception {
        try (var stopped = WindowsTestJob.create()) {
            ProcessHandle stoppedChild = startOrphan(stopped, directory.resolve("stopped"));
            ProcessHandle otherChild;
            try (var other = WindowsTestJob.create()) {
                otherChild = startOrphan(other, directory.resolve("other"));

                WindowsTestJob.stop(stopped.name());
                stoppedChild.onExit().get(10, TimeUnit.SECONDS);
                assertTrue(otherChild.isAlive(), "Stopping one job killed the child of a separate run");
            }
            otherChild.onExit().get(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void explainsTemporaryDirectoriesOutsideTheSystemCodePage() {
        String original = System.getProperty("java.io.tmpdir");
        String unsupported = "C:\\\uD83D\uDE00";
        System.setProperty("java.io.tmpdir", unsupported);
        try {
            IOException error = assertThrows(IOException.class, WindowsTestJob::create);
            assertTrue(error.getMessage().contains(unsupported), error.getMessage());
        } finally {
            System.setProperty("java.io.tmpdir", original);
        }
    }

    private ProcessHandle startOrphan(WindowsTestJob job, Path marker) throws Exception {
        String java = WindowsTestJob.javaExecutable();
        var command = new ArrayList<String>();
        command.add(java);
        command.addAll(WindowsTestJob.launcherArguments(job.name()));
        command.addAll(probeArguments("spawn", marker));
        Path output = marker.resolveSibling(marker.getFileName() + ".log");
        var builder = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile());
        builder.environment().put(WindowsTestJob.EXECUTABLE_ENV, java);
        Process launcher = builder.start();
        try {
            assertTrue(launcher.waitFor(30, TimeUnit.SECONDS), () -> readOutput(output));
            assertEquals(0, launcher.exitValue(), () -> readOutput(output));
            long pid = Long.parseLong(Files.readString(marker));
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).orElseThrow();
        } finally {
            if (launcher.isAlive()) launcher.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
        }
    }

    private static String readOutput(Path output) {
        try {
            return Files.readString(output);
        } catch (IOException error) {
            return error.toString();
        }
    }

    private static List<String> probeArguments(String mode, Path marker) throws Exception {
        var location = Probe.class.getProtectionDomain().getCodeSource().getLocation().toURI();
        return List.of("-cp", Path.of(location).toString(), Probe.class.getName(), mode, marker.toString());
    }

    public static final class Probe {
        public static void main(String[] args) throws Exception {
            if (args[0].equals("hold")) {
                Thread.sleep(TimeUnit.MINUTES.toMillis(2));
                return;
            }
            Path marker = Path.of(args[1]);
            var command = new ArrayList<String>();
            command.add(ProcessHandle.current().info().command().orElseThrow());
            command.addAll(probeArguments("hold", marker));
            Process child = new ProcessBuilder(command).inheritIO().start();
            Files.writeString(marker, Long.toString(child.pid()));
            if (args[0].equals("spawnAndHold")) {
                System.out.println(child.pid());
                child.waitFor();
            }
        }
    }
}
