package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.kyoki.unbound.spatial.CoordinateText;
import dev.kyoki.unbound.spatial.SpaceId;
import java.nio.charset.StandardCharsets;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Blocks;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.command.argument.NbtCompoundArgumentType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.Registries;
import org.apache.commons.lang3.StringUtils;
import org.junit.jupiter.api.Test;

class InspectionArgumentTest {
    @Test void everyUtf16UnitSurvivesBothNativeArgumentParsers() throws Exception {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        var space = new SpaceId("test:inspection");
        var target = CoordinateText.parse(space, "-10^(10^100)+1", "-13/3", "TREE(3)-7");
        var base = CoordinateText.parse(space, "0", "0", "0");
        for (int high = 0; high < 256; high++) {
            var text = new StringBuilder();
            for (int low = 0; low < 256; low++) text.append((char) (high * 256 + low)).append(' ');
            var data = new NbtCompound();
            data.putString("Lock", text.toString());
            for (String prefix : new String[]{"setblock ~ ~ ~ ", "summon minecraft:marker ~ ~ ~ "}) {
                boolean block = prefix.startsWith("setblock");
                String action = prefix + (block ? "minecraft:barrel[facing=west]" : "") + data;
                String copy = CoordinateText.inspect(target, action);
                // Long commands go through inspector Paste. Also check the filters independently of the chat length.
                assertEquals(copy, StringUtils.normalizeSpace(SharedConstants.stripInvalidChars(copy)));
                assertEquals(copy, new String(copy.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
                assertEquals(target, CoordinateText.paste(copy, base, 2));
                var reader = new StringReader(copy.substring(copy.indexOf("inspect ") + "inspect ".length()));
                String[] axes = new String[3];
                for (int axis = 0; axis < 3; axis++) {
                    axes[axis] = StringArgumentType.string().parse(reader);
                    reader.expect(' ');
                }
                assertEquals(target, CoordinateText.parse(space, axes[0], axes[1], axes[2]));
                String decoded = CoordinateText.parseInspectionAction(StringArgumentType.string().parse(reader));
                assertFalse(reader.canRead());
                assertEquals(action, decoded);
                var argument = new StringReader(decoded.substring(prefix.length()));
                if (block) {
                    var parsed = BlockArgumentParser.block(Registries.BLOCK.getReadOnlyWrapper(), argument, true);
                    assertTrue(parsed.blockState().isOf(Blocks.BARREL));
                    assertEquals(data, parsed.nbt());
                } else {
                    assertEquals(data, NbtCompoundArgumentType.nbtCompound().parse(argument));
                }
                assertFalse(argument.canRead());
            }
        }
    }
}
