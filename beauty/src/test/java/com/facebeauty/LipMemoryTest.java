package com.facebeauty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Lip memory: occluders over the mouth (a hand, a brush) must not take lip colour. */
public class LipMemoryTest {

    /** The composite shader as compiled without the lip memory (GPUs with 8 texture units). */
    static String withoutLipMemory(String fs) {
        return fs.replaceAll("(?s)#ifdef LIP_MEM\\n.*?#endif\\n", "");
    }

    private static int samplers(String fs) {
        int n = 0;
        for (String s : fs.split("\n")) {
            if (s.startsWith("uniform sampler2D ") || s.startsWith("uniform INPUT_SAMPLER ")) n++;
        }
        return n;
    }

    @Test
    public void ninthSamplerOnlyWithLipMemory() {
        String fs = Shaders.COMPOSITE_FS;
        assertEquals(9, samplers(fs));
        String plain = withoutLipMemory(fs);
        assertEquals(8, samplers(plain));
        assertFalse(plain.contains("uLipMem"));
        assertFalse(plain.contains("LIP_MEM_RANGE"));
        // Every #ifdef LIP_MEM block is closed before the next one starts (no nesting to confuse it).
        assertEquals(count(fs, "#ifdef LIP_MEM\n"), 2);
    }

    @Test
    public void memoryShaderReadsTheSameReferences() {
        String m = Shaders.LIP_MEMORY_FS;
        assertEquals(2, samplers(m));
        for (String u : new String[]{"uMkFace[MAX_BODY]", "uMkLip[MAX_BODY]", "uMkSkin[MAX_BODY]", "uState[MAX_BODY]"}) {
            assertTrue(u, m.contains("uniform vec4 " + u + ";"));
        }
        // Range shared with the composite's decode (Java constant spliced into both).
        assertTrue(m.contains("#define RANGE " + Shaders.LIP_MEM_RANGE + "\n"));
        assertTrue(Shaders.COMPOSITE_FS.contains("(2.0 * LIP_MEM_RANGE)"));
    }

    private static int count(String s, String sub) {
        int n = 0;
        for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1)) n++;
        return n;
    }
}
