package com.jsoizo.komutant.process;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.BaseTSD.SIZE_T;
import com.sun.jna.platform.win32.BaseTSD.ULONG_PTR;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.win32.StdCallLibrary;

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

public final class WindowsTestJob implements AutoCloseable {
    static final String EXECUTABLE_ENV = "KOMUTANT_WINDOWS_TEST_EXE";
    private static final int JOB_OBJECT_ASSIGN_PROCESS = 0x0001;
    private static final int JOB_OBJECT_TERMINATE = 0x0008;
    private static final int JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE = 0x2000;
    private static final int JOB_OBJECT_EXTENDED_LIMIT_INFORMATION = 9;
    private static final int ERROR_FILE_NOT_FOUND = 2;
    private static final int ERROR_ALREADY_EXISTS = 183;

    private final String name;
    private HANDLE handle;

    private WindowsTestJob(String name, HANDLE handle) {
        this.name = name;
        this.handle = handle;
    }

    static WindowsTestJob create() throws IOException {
        requireLoadablePaths();
        String name = "Local\\Komutant-" + UUID.randomUUID();
        var limits = new ExtendedLimits();
        limits.basic.limitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
        JobApi api = JobApi.INSTANCE;
        Native.setLastError(0);
        HANDLE handle = api.CreateJobObjectW(null, new WString(name));
        int error = Native.getLastError();
        if (handle == null) throw failure("CreateJobObjectW", error);
        if (error == ERROR_ALREADY_EXISTS) {
            Kernel32.INSTANCE.CloseHandle(handle);
            throw failure("CreateJobObjectW", error);
        }
        if (!api.SetInformationJobObject(handle, JOB_OBJECT_EXTENDED_LIMIT_INFORMATION, limits, limits.size())) {
            var failure = failure("SetInformationJobObject", Native.getLastError());
            Kernel32.INSTANCE.CloseHandle(handle);
            throw failure;
        }
        return new WindowsTestJob(name, handle);
    }

    String name() {
        return name;
    }

    @Override
    public void close() throws IOException {
        if (handle == null) return;
        if (!Kernel32.INSTANCE.CloseHandle(handle)) throw failure("CloseHandle", Native.getLastError());
        handle = null;
    }

    static void stop(String name) throws IOException {
        HANDLE handle = JobApi.INSTANCE.OpenJobObjectW(JOB_OBJECT_TERMINATE, false, new WString(name));
        if (handle == null) {
            int error = Native.getLastError();
            if (error == ERROR_FILE_NOT_FOUND) return;
            throw failure("OpenJobObjectW", error);
        }
        try (var job = new WindowsTestJob(name, handle)) {
            if (!JobApi.INSTANCE.TerminateJobObject(job.handle, 1)) {
                throw failure("TerminateJobObject", Native.getLastError());
            }
        }
    }

    static String javaExecutable() {
        return Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
    }

    static List<String> launcherArguments(String name) {
        // JNA loads a native library, which a future JDK blocks without this option
        return List.of(
            "--enable-native-access=ALL-UNNAMED", "-cp", String.join(File.pathSeparator, classpath()), WindowsTestJob.class.getName(), name
        );
    }

    /** The Java launcher reads its class path, and the JVM loads native libraries, in the system code page. */
    private static void requireLoadablePaths() throws IOException {
        Charset codePage = Charset.forName(System.getProperty("sun.jnu.encoding"));
        requireEncodable(System.getProperty("java.io.tmpdir"), codePage, "Set TEMP and TMP to a path supported by that code page, then stop the running daemons with gradlew --stop.");
        for (String entry : classpath()) {
            requireEncodable(entry, codePage, "Use a Gradle user home path supported by that code page.");
        }
    }

    static void requireEncodable(String path, Charset codePage, String advice) throws IOException {
        if (codePage.newEncoder().canEncode(path)) return;
        throw new IOException(
            "Cannot start the Windows tests because the system code page " + codePage + " does not support all characters in " + path + ". " + advice
        );
    }

    private static List<String> classpath() {
        return Stream.of(WindowsTestJob.class, Native.class, Kernel32.class).map(WindowsTestJob::classpathEntry).distinct().toList();
    }

    private static String classpathEntry(Class<?> type) {
        try {
            return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException error) {
            throw new IllegalStateException("Could not locate " + type.getName(), error);
        }
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        String name = args[0];
        HANDLE handle = JobApi.INSTANCE.OpenJobObjectW(JOB_OBJECT_ASSIGN_PROCESS, false, new WString(name));
        if (handle == null) throw failure("OpenJobObjectW", Native.getLastError());
        try (var job = new WindowsTestJob(name, handle)) {
            if (!JobApi.INSTANCE.AssignProcessToJobObject(job.handle, Kernel32.INSTANCE.GetCurrentProcess())) {
                throw failure("AssignProcessToJobObject", Native.getLastError());
            }
        }
        // Close the launcher's handle before starting the test so the owning Gradle can kill the job by closing its handle.
        var command = new ArrayList<String>();
        command.add(Objects.requireNonNull(System.getenv(EXECUTABLE_ENV), EXECUTABLE_ENV));
        command.addAll(Arrays.asList(args).subList(1, args.length));
        var builder = new ProcessBuilder(command).inheritIO();
        builder.environment().remove(EXECUTABLE_ENV);
        System.exit(builder.start().waitFor());
    }

    private static IOException failure(String operation, int error) {
        return new IOException(operation + " failed for the Windows test job (Windows error " + error + ")");
    }

    private interface JobApi extends StdCallLibrary {
        JobApi INSTANCE = Native.load("kernel32", JobApi.class);

        HANDLE CreateJobObjectW(Pointer attributes, WString name);
        HANDLE OpenJobObjectW(int access, boolean inherit, WString name);
        boolean SetInformationJobObject(HANDLE job, int informationClass, ExtendedLimits limits, int size);
        boolean AssignProcessToJobObject(HANDLE job, HANDLE process);
        boolean TerminateJobObject(HANDLE job, int exitCode);
    }

    @Structure.FieldOrder({
        "perProcessUserTimeLimit", "perJobUserTimeLimit", "limitFlags", "minimumWorkingSetSize",
        "maximumWorkingSetSize", "activeProcessLimit", "affinity", "priorityClass", "schedulingClass"
    })
    public static class BasicLimits extends Structure {
        public long perProcessUserTimeLimit;
        public long perJobUserTimeLimit;
        public int limitFlags;
        public SIZE_T minimumWorkingSetSize = new SIZE_T();
        public SIZE_T maximumWorkingSetSize = new SIZE_T();
        public int activeProcessLimit;
        public ULONG_PTR affinity = new ULONG_PTR();
        public int priorityClass;
        public int schedulingClass;
    }

    @Structure.FieldOrder({
        "basic", "ioCounters", "processMemoryLimit", "jobMemoryLimit", "peakProcessMemoryUsed", "peakJobMemoryUsed"
    })
    public static class ExtendedLimits extends Structure {
        public BasicLimits basic = new BasicLimits();
        public long[] ioCounters = new long[6];
        public SIZE_T processMemoryLimit = new SIZE_T();
        public SIZE_T jobMemoryLimit = new SIZE_T();
        public SIZE_T peakProcessMemoryUsed = new SIZE_T();
        public SIZE_T peakJobMemoryUsed = new SIZE_T();
    }
}
