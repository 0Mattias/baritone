package baritone;

import com.mojang.brigadier.*;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.*;
import net.minecraft.data.registries.VanillaRegistries;
import org.junit.Test;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;

/** Whether the server of this version still takes the commands of our test lists, and what its rules are called. */
public class CommandsProbe {

    @Test
    public void commands() throws Exception {
        TestSettings.get();
        CommandBuildContext context = Commands.createValidationContext(VanillaRegistries.createLookup());
        CommandDispatcher<CommandSourceStack> all = new Commands(Commands.CommandSelection.DEDICATED, context).getDispatcher();
        CommandSourceStack source = TestBaritone.allocate(CommandSourceStack.class);
        for (Field f : CommandSourceStack.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            if (f.getType() == int.class) f.setInt(source, 4);
            else if (f.getType().getSimpleName().equals("PermissionSet")) {
                for (Field c : f.getType().getDeclaredFields()) {
                    if (Modifier.isStatic(c.getModifiers()) && c.getType() == f.getType() && c.getName().contains("ALL")) { c.setAccessible(true); f.set(source, c.get(null)); }
                }
                System.out.println("@X permissions " + (f.get(source) != null));
            }
        }
        System.out.println("@X rules " + new TreeSet<>(all.getRoot().getChild("gamerule").getChildren().stream().map(c -> c.getName()).toList()));
        System.out.println("@X time " + all.getRoot().getChild("time").getChildren().stream().map(c -> c.getName()).toList());
        int good = 0;
        for (String line : Files.readAllLines(Paths.get("commands.txt"))) {
            String[] w = line.split("\t", 2);
            try {
                ParseResults<CommandSourceStack> r = all.parse(new StringReader(w[1]), source);
                if (r.getReader().canRead()) {
                    String why = r.getExceptions().values().stream().map(CommandSyntaxException::getMessage).findFirst().orElse("unknown word");
                    System.out.println("@X REFUSED " + w[0] + " | " + w[1] + " | at " + r.getReader().getCursor() + " " + why);
                } else if (r.getContext().getCommand() == null) System.out.println("@X UNFINISHED " + w[0] + " | " + w[1]);
                else good++;
            } catch (Throwable t) {
                System.out.println("@X THROWN " + w[0] + " | " + w[1] + " | " + t);
            }
        }
        System.out.println("@X taken " + good);
    }
}
