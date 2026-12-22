package dev.zyros.gurtedit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.List;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import org.junit.Test;

public class MicroTest {

    private static NBTTagCompound te(Object... idShapeMaterial) {
        NBTTagList l = new NBTTagList();
        for (int i = 0; i < idShapeMaterial.length; i += 3) {
            NBTTagCompound p = new NBTTagCompound();
            p.setString("id", (String) idShapeMaterial[i]);
            p.setByte("shape", ((Integer) idShapeMaterial[i + 1]).byteValue());
            p.setString("material", (String) idShapeMaterial[i + 2]);
            l.appendTag(p);
        }
        NBTTagCompound t = new NBTTagCompound();
        t.setTag("parts", l);
        return t;
    }

    private static String drops(NBTTagCompound t) {
        List<Micro.Drop> d = Micro.dropsOf(t);
        if (d == null) return null;
        StringBuilder s = new StringBuilder();
        for (Micro.Drop x : d) s.append(x.count)
            .append('x')
            .append(x.damage)
            .append(x.material)
            .append(' ');
        return s.toString()
            .trim();
    }

    @Test
    public void strip() {
        assertEquals("1x769a", drops(te("mcr_edge", 0x1B, "a")));
        assertEquals("1x769a", drops(te("mcr_post", 0x10, "a")));
    }

    @Test
    public void oddSizesSplitAsTheModDropsThem() {
        assertEquals("1x4a 1x2a 1x1a", drops(te("mcr_face", 0x70, "a")));
        assertEquals("1x258a 1x257a", drops(te("mcr_hllw", 0x35, "a")));
    }

    @Test
    public void everyPartIsCharged() {
        assertEquals("1x513a 1x2b", drops(te("mcr_cnr", 0x17, "a", "mcr_face", 0x20, "b")));
    }

    @Test
    public void anythingElseIsRefusedWhole() {
        assertNull(drops(te("mcr_face", 0x10, "a", "pr_insulated", 0x10, "a")));
        assertNull(drops(te("mcr_face", 0x00, "a")));
        assertNull(drops(te("mcr_face", 0x80, "a")));
        assertNull(drops(te("mcr_face", 0x10, "")));
        assertNull(drops(te()));
        assertNull(drops(new NBTTagCompound()));
    }
}
