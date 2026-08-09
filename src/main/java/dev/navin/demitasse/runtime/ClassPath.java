package dev.navin.demitasse.runtime;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Where class files come from: directories and jars, searched in order.
 *
 * <p>First match wins, as it does for a real class path — which is also why
 * shadowing bugs are so much fun to diagnose. Jars are held open for the life of
 * the VM rather than reopened per lookup, so {@link #close()} matters.
 */
public final class ClassPath implements AutoCloseable {

    private sealed interface Entry extends AutoCloseable {
        Optional<byte[]> find(String internalName);

        @Override
        void close() throws IOException;
    }

    private record Directory(Path root) implements Entry {
        @Override
        public Optional<byte[]> find(String internalName) {
            Path file = root;
            // Resolve segment by segment: a name containing ".." must not escape the root.
            for (String segment : internalName.split("/")) {
                if (segment.equals("..") || segment.isEmpty()) {
                    return Optional.empty();
                }
                file = file.resolve(segment);
            }
            file = file.resolveSibling(file.getFileName() + ".class");
            if (!Files.isRegularFile(file)) {
                return Optional.empty();
            }
            try {
                return Optional.of(Files.readAllBytes(file));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void close() {
        }
    }

    private record Jar(ZipFile zip) implements Entry {
        @Override
        public Optional<byte[]> find(String internalName) {
            ZipEntry entry = zip.getEntry(internalName + ".class");
            if (entry == null) {
                return Optional.empty();
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return Optional.of(in.readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        @Override
        public void close() throws IOException {
            zip.close();
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /** Parses a platform class path string, e.g. {@code out:libs/foo.jar}. */
    public static ClassPath parse(String spec) throws IOException {
        ClassPath cp = new ClassPath();
        for (String part : spec.split(java.io.File.pathSeparator)) {
            if (!part.isBlank()) {
                cp.add(Path.of(part));
            }
        }
        return cp;
    }

    public static ClassPath of(Path... roots) throws IOException {
        ClassPath cp = new ClassPath();
        for (Path root : roots) {
            cp.add(root);
        }
        return cp;
    }

    public ClassPath add(Path root) throws IOException {
        if (Files.isDirectory(root)) {
            entries.add(new Directory(root));
        } else if (Files.isRegularFile(root)) {
            entries.add(new Jar(new ZipFile(root.toFile())));
        } else {
            throw new IOException("class path entry does not exist: " + root);
        }
        return this;
    }

    public Optional<byte[]> find(String internalName) {
        for (Entry entry : entries) {
            Optional<byte[]> found = entry.find(internalName);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    @Override
    public void close() throws IOException {
        IOException first = null;
        for (Entry entry : entries) {
            try {
                entry.close();
            } catch (IOException e) {
                if (first == null) {
                    first = e;
                } else {
                    first.addSuppressed(e);
                }
            }
        }
        entries.clear();
        if (first != null) {
            throw first;
        }
    }
}
