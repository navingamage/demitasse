package dev.navin.demitasse;

import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Compiles Java source to class bytes in memory, using the JDK's own compiler.
 *
 * <p>Fixtures for a JVM are class files, and checking binaries into a repository
 * makes them unreviewable — you cannot see in a diff what the test actually
 * exercises. Compiling the source at test time keeps the fixture readable and
 * pins it to the JDK running the build.
 */
public final class InMemoryCompiler {

    private InMemoryCompiler() {
    }

    /**
     * Compiles one or more sources and returns every class file produced,
     * keyed by binary name (nested classes included).
     *
     * @param sources binary name to source text
     */
    public static Map<String, byte[]> compile(Map<String, String> sources) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("no system Java compiler; tests need a JDK, not a JRE");
        }

        List<JavaFileObject> units = new ArrayList<>();
        sources.forEach((name, source) -> units.add(new SourceFile(name, source)));

        StringWriterDiagnostics diagnostics = new StringWriterDiagnostics();
        try (StandardJavaFileManager standard = compiler.getStandardFileManager(null, null, null);
             CollectingFileManager manager = new CollectingFileManager(standard)) {

            // -g keeps LineNumberTable, which several tests assert on.
            boolean ok = compiler.getTask(diagnostics.writer(), manager, null,
                    List.of("-g"), null, units).call();
            if (!ok) {
                throw new IllegalStateException("fixture failed to compile:\n" + diagnostics);
            }
            return manager.classes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Convenience for the common single-class case. */
    public static byte[] compileOne(String binaryName, String source) {
        Map<String, byte[]> out = compile(Map.of(binaryName, source));
        byte[] bytes = out.get(binaryName);
        if (bytes == null) {
            throw new IllegalStateException("compiled " + out.keySet() + " but not " + binaryName);
        }
        return bytes;
    }

    private static final class SourceFile extends SimpleJavaFileObject {
        private final String source;

        SourceFile(String binaryName, String source) {
            super(URI.create("string:///" + binaryName.replace('.', '/') + Kind.SOURCE.extension), Kind.SOURCE);
            this.source = source;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return source;
        }
    }

    private static final class ClassOutput extends SimpleJavaFileObject {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        ClassOutput(String binaryName) {
            super(URI.create("mem:///" + binaryName.replace('.', '/') + Kind.CLASS.extension), Kind.CLASS);
        }

        @Override
        public OutputStream openOutputStream() {
            return buffer;
        }

        byte[] bytes() {
            return buffer.toByteArray();
        }
    }

    private static final class CollectingFileManager
            extends ForwardingJavaFileManager<StandardJavaFileManager> {

        private final Map<String, ClassOutput> emitted = new HashMap<>();

        CollectingFileManager(StandardJavaFileManager delegate) {
            super(delegate);
        }

        @Override
        public JavaFileObject getJavaFileForOutput(Location location, String className,
                                                   JavaFileObject.Kind kind, FileObject sibling) {
            ClassOutput out = new ClassOutput(className);
            emitted.put(className, out);
            return out;
        }

        Map<String, byte[]> classes() {
            Map<String, byte[]> out = new HashMap<>();
            emitted.forEach((name, file) -> out.put(name, file.bytes()));
            return out;
        }
    }

    private static final class StringWriterDiagnostics {
        private final java.io.StringWriter writer = new java.io.StringWriter();

        java.io.Writer writer() {
            return writer;
        }

        @Override
        public String toString() {
            return writer.toString();
        }
    }
}
