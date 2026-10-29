package dev.kyoki.unbound.worldgen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.util.math.ChunkPos;
import org.junit.jupiter.api.Test;

class StrongholdAdapterTest {
    @Test void finiteVanillaCandidatesMatchIndependentRandomAndRingGolden() {
        // Independent Python implementation of the 48-bit LCG and source ring progression, seed 12345, distance32/spread3/count128.
        var candidates = LogicalStrongholds.vanillaCandidates(12345, 32, 3, 128);
        assertEquals(128, candidates.size());
        int[] indices = {0, 1, 2, 3, 7, 31, 63, 126, 127};
        int[][] chunks = {{-105, 124}, {-39, -107}, {114, 21}, {293, 0}, {-177, -306}, {469, -534}, {1011, -371}, {-448, 1441}, {-1163, 868}};
        long[] splitSeeds = {-3078921119283744887L, 4344647195749500666L, 8265573421575953197L, -4263262838430303025L,
                6472265773460362391L, -8750040877746075818L, 8154790603344429170L, 7126723266816671404L, 5783091486001290789L};
        for (int i = 0; i < indices.length; i++) {
            assertEquals(new ChunkPos(chunks[i][0], chunks[i][1]), candidates.get(indices[i]).chunk());
            assertEquals(splitSeeds[i], candidates.get(indices[i]).biomeSeed());
        }
        assertThrows(UnsupportedOperationException.class, () -> candidates.clear());
    }

    @Test void finiteCandidatesAreDeterministicAndKeepVanillaZeroCountBehaviour() {
        assertEquals(List.of(), LogicalStrongholds.vanillaCandidates(123, 32, 3, 0));
        assertEquals(LogicalStrongholds.vanillaCandidates(-1, 32, 3, 128), LogicalStrongholds.vanillaCandidates(-1, 32, 3, 128));
        assertNotEquals(LogicalStrongholds.vanillaCandidates(1, 32, 3, 128), LogicalStrongholds.vanillaCandidates(2, 32, 3, 128));
    }
}
