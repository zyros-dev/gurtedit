package dev.zyros.gurtedit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

public class PolicyTest {

    @Test
    public void bundledPolicyLoadsAndIgnoresWorldEditWand() throws Exception {
        Policy p = Policy.compile(Policy.bundled(), "default-policy.js");
        assertTrue(p.ignoreVeto("com.sk89q.worldedit.forge.ForgeWorldEdit.onBlockBreak", "worldedit"));
        assertFalse(p.ignoreVeto("serverutils.ServerUtilitiesClaims.onBreak", "ServerUtilities"));
    }

    @Test
    public void syntaxErrorIsRejectedWithLine() {
        try {
            Policy.compile("function exclude(b) {\n  return (\n}\nfunction ignoreVeto(l, m) { return false; }", "p.js");
            fail("accepted a syntax error");
        } catch (Policy.Bad e) {
            assertTrue(
                e.getMessage(),
                e.getMessage()
                    .startsWith("p.js:"));
        }
    }

    @Test
    public void missingFunctionIsRejected() {
        try {
            Policy.compile("function exclude(b) { return null; }", "p.js");
            fail("accepted a policy without ignoreVeto");
        } catch (Policy.Bad e) {
            assertTrue(
                e.getMessage(),
                e.getMessage()
                    .contains("ignoreVeto"));
        }
    }

    @Test
    public void endlessLoopIsCutOffAtReload() {
        try {
            Policy.compile(
                "function exclude(b) { while (true) {} }\nfunction ignoreVeto(l, m) { return false; }",
                "p.js");
            fail("accepted an endless loop");
        } catch (Policy.Bad e) {
            assertTrue(
                e.getMessage(),
                e.getMessage()
                    .contains("too long"));
        }
    }

    @Test
    public void runtimeErrorInIgnoreVetoMeansTheVetoCounts() throws Exception {
        Policy p = Policy.compile(
            "function exclude(b) { return null; }\nfunction ignoreVeto(l, m) { if (m === 'boom') return x.y; return false; }",
            "p.js");
        assertFalse(p.ignoreVeto("a.B.c", "boom"));
    }

    @Test
    public void noJavaAccess() {
        try {
            Policy.compile(
                "var r = java.lang.Runtime;\nfunction exclude(b) { return null; }\nfunction ignoreVeto(l, m) { return false; }",
                "p.js");
            fail("script reached java.lang");
        } catch (Policy.Bad e) {
            assertEquals(
                true,
                e.getMessage()
                    .contains("java"));
        }
    }
}
