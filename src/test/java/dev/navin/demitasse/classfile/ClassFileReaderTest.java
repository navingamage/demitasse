package dev.navin.demitasse.classfile;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ClassFileReaderTest {

    /**
     * The most honest fixture available: the reader is pointed at a class file
     * produced by the same JDK that is running the test.
     */
    private static byte[] classBytes(Class<?> type) throws IOException {
        String resource = "/" + type.getName().replace('.', '/') + ".class";
        try (InputStream in = ClassFileReaderTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "no class file on the classpath for " + type);
            return in.readAllBytes();
        }
    }

    @Test
    @DisplayName("parses a real class file end to end")
    void parsesRealClassFile() throws IOException {
        ClassFile cf = ClassFileReader.read(classBytes(ClassFileReaderTest.class));

        assertEquals("dev/navin/demitasse/classfile/ClassFileReaderTest", cf.thisClass());
        assertEquals("java/lang/Object", cf.superClass());
        assertFalse(cf.isInterface());
        assertTrue(cf.majorVersion() >= 65, "built with at least Java 21");
        assertTrue(cf.constantPool().count() > 1);
        assertEquals("ClassFileReaderTest.java", cf.sourceFile().orElseThrow());
    }

    @Test
    @DisplayName("java/lang/Object is the one class with no superclass")
    void objectHasNoSuperClass() throws IOException {
        ClassFile cf = ClassFileReader.read(classBytes(Object.class));
        assertNull(cf.superClass());
        assertFalse(cf.hasSuperClass());
        assertTrue(cf.findMethod("hashCode", "()I").isPresent());
    }

    @Test
    @DisplayName("methods carry a Code attribute with sane frame sizes")
    void methodsHaveCode() throws IOException {
        ClassFile cf = ClassFileReader.read(classBytes(ClassFileReaderTest.class));
        MemberInfo m = cf.findMethod("parsesRealClassFile", "()V").orElseThrow();

        Attribute.Code code = m.code().orElseThrow();
        assertTrue(code.maxStack() > 0);
        assertTrue(code.maxLocals() >= 1, "instance method has at least 'this'");
        assertTrue(code.code().length > 0);
        assertTrue(code.lineNumbers().isPresent(), "compiled with -g");
    }

    @Test
    @DisplayName("abstract methods have no Code attribute")
    void abstractMethodsHaveNoCode() throws IOException {
        ClassFile cf = ClassFileReader.read(classBytes(Runnable.class));
        MemberInfo run = cf.findMethod("run", "()V").orElseThrow();

        assertTrue(run.isAbstract());
        assertTrue(run.code().isEmpty());
        assertTrue(cf.isInterface());
    }

    @Test
    @DisplayName("rejects a file that is not a class file")
    void rejectsBadMagic() {
        byte[] notAClass = { 'h', 'e', 'l', 'l', 'o' };
        ClassFormatException e = assertThrows(ClassFormatException.class,
                () -> ClassFileReader.read(notAClass));
        assertTrue(e.getMessage().contains("0xCAFEBABE"), e.getMessage());
    }

    @Test
    @DisplayName("rejects a truncated class file instead of returning a half-parsed one")
    void rejectsTruncatedFile() throws IOException {
        byte[] full = classBytes(ClassFileReaderTest.class);
        byte[] truncated = Arrays.copyOf(full, full.length / 2);

        assertThrows(ClassFormatException.class, () -> ClassFileReader.read(truncated));
    }

    @Test
    @DisplayName("rejects trailing bytes after a structurally complete class")
    void rejectsTrailingBytes() throws IOException {
        byte[] full = classBytes(ClassFileReaderTest.class);
        byte[] padded = Arrays.copyOf(full, full.length + 4);

        ClassFormatException e = assertThrows(ClassFormatException.class,
                () -> ClassFileReader.read(padded));
        assertTrue(e.getMessage().contains("trailing"), e.getMessage());
    }

    @Test
    @DisplayName("major version maps to the marketing name")
    void versionNaming() {
        assertEquals("Java SE 21", ClassFile.javaVersion(65));
        assertEquals("Java SE 8", ClassFile.javaVersion(52));
        assertEquals("JDK 1.1", ClassFile.javaVersion(45));
    }
}
