package dev.navin.demitasse.classfile;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DescriptorTest {

    @Test
    @DisplayName("field descriptors parse to the right type shape")
    void fieldDescriptors() {
        assertEquals(Descriptor.Type.Primitive.INT, Descriptor.parseField("I"));
        assertEquals(new Descriptor.Type.Reference("java/lang/String"),
                Descriptor.parseField("Ljava/lang/String;"));

        Descriptor.Type.Array arr = assertInstanceOf(Descriptor.Type.Array.class,
                Descriptor.parseField("[[Ljava/lang/Object;"));
        assertEquals(2, arr.dimensions());
        assertEquals("java.lang.Object[][]", arr.pretty());
    }

    @Test
    @DisplayName("long and double occupy two slots, everything else one")
    void slotWidths() {
        assertEquals(2, Descriptor.parseField("J").slots());
        assertEquals(2, Descriptor.parseField("D").slots());
        assertEquals(1, Descriptor.parseField("I").slots());
        assertEquals(1, Descriptor.parseField("[J").slots(), "an array reference is one slot");
    }

    @ParameterizedTest(name = "{0} takes {1} argument slot(s)")
    @CsvSource({
            "'()V', 0",
            "'(I)V', 1",
            "'(J)V', 2",
            "'(JD)V', 4",
            "'(IJI)V', 4",
            "'(Ljava/lang/String;)V', 1",
            "'([Ljava/lang/String;)V', 1",
            "'([[I)V', 1",
            "'(ZBCSIFJD)V', 10",
            "'(Ljava/lang/String;JLjava/util/List;)Z', 4",
    })
    @DisplayName("argument slots are counted the way the callee's locals are laid out")
    void argumentSlots(String descriptor, int expected) {
        assertEquals(expected, Descriptor.argumentSlots(descriptor));
        assertEquals(expected, Descriptor.parseMethod(descriptor).argumentSlots(),
                "the fast path must agree with the full parse");
    }

    @Test
    @DisplayName("return type is recovered from the tail, not by scanning parameters")
    void returnTypes() {
        assertEquals('V', Descriptor.returnTypeCode("()V"));
        assertEquals('I', Descriptor.returnTypeCode("(Ljava/lang/String;)I"));
        assertEquals('L', Descriptor.returnTypeCode("()Ljava/lang/String;"));
        assertEquals('[', Descriptor.returnTypeCode("()[[B"));

        assertFalse(Descriptor.parseMethod("()V").returnsValue());
        assertTrue(Descriptor.parseMethod("()I").returnsValue());
    }

    @Test
    @DisplayName("a method descriptor pretty-prints like source")
    void prettyPrinting() {
        Descriptor.Method m = Descriptor.parseMethod("(Ljava/lang/String;[IJ)Ljava/util/List;");
        assertEquals("java.util.List of(java.lang.String, int[], long)", m.pretty("of"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",                      // empty
            "Q",                     // unknown primitive code
            "Ljava/lang/String",     // unterminated object type
            "II",                    // two types where one was expected
            "(I",                    // unterminated parameter list
            "()",                    // missing return type
            "(I)VV",                 // trailing junk
    })
    @DisplayName("malformed descriptors are rejected, not silently half-read")
    void rejectsMalformed(String descriptor) {
        assertThrows(ClassFormatException.class, () -> {
            if (descriptor.startsWith("(")) {
                Descriptor.parseMethod(descriptor);
            } else {
                Descriptor.parseField(descriptor);
            }
        });
    }
}
