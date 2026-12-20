package dev.zyros.gurtedit;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;

import org.junit.Test;

public class RuleSetTest {

    private static RuleSet rs(String... lines) {
        return RuleSet.parse(Arrays.asList(lines));
    }

    @Test
    public void allowNaturalDeny() {
        RuleSet r = rs(
            "# comment",
            "allow minecraft:sandstone",
            "natural minecraft:sandstone:0   # generates in deserts",
            "allow chisel:*",
            "deny chisel:present",
            "natural minecraft:stone");
        assertEquals(RuleSet.Verdict.PLACE_ONLY, r.verdict("minecraft:sandstone", 0));
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, r.verdict("minecraft:sandstone", 1));
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, r.verdict("chisel:marble", 7));
        assertEquals(RuleSet.Verdict.NO, r.verdict("chisel:present", 0));
        assertEquals(RuleSet.Verdict.PLACE_ONLY, r.verdict("minecraft:stone", 0));
        assertEquals(RuleSet.Verdict.NO, r.verdict("gregtech:gt.blockmachines", 0));
        assertEquals(RuleSet.Verdict.NO, r.verdict(null, 0));
        assertEquals(
            0,
            r.errors()
                .size());
    }

    @Test
    public void bareNameIsMinecraft() {
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, rs("allow minecraft:glass").verdict("glass", 0));
    }

    @Test
    public void errorsAreReportedAndSkipped() {
        RuleSet r = rs(
            "allow",
            "permit minecraft:glass",
            "allow glass",
            "allow minecraft:glass:x",
            "allow minecraft:glass:16",
            "allow minecraft:wool:3");
        assertEquals(
            5,
            r.errors()
                .size());
        assertEquals(1, r.size());
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, r.verdict("minecraft:wool", 3));
        assertEquals(RuleSet.Verdict.NO, r.verdict("minecraft:wool", 4));
    }

    @Test
    public void bundledDefaultParsesClean() throws Exception {
        java.io.InputStream in = getClass().getResourceAsStream("/assets/gurtedit/default-whitelist.txt");
        java.util.List<String> lines = new java.util.ArrayList<>();
        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.InputStreamReader(in, "UTF-8"))) {
            for (String l; (l = br.readLine()) != null;) lines.add(l);
        }
        RuleSet r = RuleSet.parse(lines);
        assertEquals(
            0,
            r.errors()
                .size());
        assertEquals(RuleSet.Verdict.PLACE_ONLY, r.verdict("minecraft:stone", 0));
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, r.verdict("minecraft:stonebrick", 3));
        assertEquals(RuleSet.Verdict.NO, r.verdict("minecraft:obsidian", 0));
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, r.verdict(ArchCraft.SHAPE, 0));
        assertEquals(RuleSet.Verdict.PLACE_AND_REMOVE, r.verdict(ArchCraft.SHAPE_GLOW, 0));
        assertEquals(RuleSet.Verdict.NO, r.verdict("ArchitectureCraft:sawbench", 0));
    }
}
