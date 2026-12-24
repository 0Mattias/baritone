package baritone;

import org.junit.Test;
import java.lang.reflect.*;

/** What the fields and methods that our tests fill in are called in this version */
public class MembersProbe {
    @Test
    public void members() throws Exception {
        for (String name : new String[]{"net.minecraft.client.Minecraft", "net.minecraft.client.renderer.GameRenderer", "net.minecraft.client.Camera", "net.minecraft.client.gui.Gui", "net.minecraft.world.entity.item.ItemEntity", "net.minecraft.world.entity.LivingEntity"}) {
            Class<?> c;
            try { c = Class.forName(name, false, getClass().getClassLoader()); } catch (Throwable t) { System.out.println("@X no " + name); continue; }
            for (Field f : c.getDeclaredFields()) System.out.println("@X F " + c.getSimpleName() + "." + f.getName() + " " + f.getType().getSimpleName());
            for (Method m : c.getDeclaredMethods()) if (m.getName().matches(".*(amera|creen|quipment|quip|ItemStack|getItem).*")) System.out.println("@X M " + c.getSimpleName() + "." + m.getName() + "/" + m.getParameterCount() + " " + m.getReturnType().getSimpleName());
        }
    }
}
