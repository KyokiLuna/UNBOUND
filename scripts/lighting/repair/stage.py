"""Build private class overlays for the repair comparison, outside every shipped source set."""
import argparse
from pathlib import Path
import tempfile

def change(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f'check the pinned source for {old!r}')
    return text.replace(old, new)

def stage(parent, *, disabled):
    here = Path(__file__).resolve().parent
    worldgen = Path('src/main/java/dev/kyoki/unbound/worldgen')
    out = Path(tempfile.mkdtemp(dir=parent, prefix='disabled-' if disabled else 'live-'))
    hook = (worldgen/'mixin/LightQueueMixin.java').read_text()
    hook = change(hook, 'import dev.kyoki.unbound.worldgen.GenerationLightQueue;', '''import dev.kyoki.unbound.worldgen.GenerationLightQueue;
import dev.kyoki.unbound.worldgen.LiveRepair;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;
import org.spongepowered.asm.mixin.Unique;''')
    hook = change(hook, 'implements GenerationLightQueue.Access {', '''implements GenerationLightQueue.Access, LiveRepair.Access {
    @Unique private LiveRepair unbound$live;
    @Override public void unbound$swap(LongArrayFIFOQueue old, LongArrayFIFOQueue next) {
        if (field_44735 instanceof LiveRepair.Tap tap) tap.swap(old,next);
        else {
            if (field_44735 != old) throw new AssertionError("unexpected live queue");
            field_44735 = next;
        }
    }
    @Override public LiveRepair unbound$repair() { return unbound$live; }''')
    hook = change(hook, '        field_44735 = GenerationLightQueue.install(field_44735);', '''        field_44735 = GenerationLightQueue.install(field_44735);
        if ((Object)this instanceof ChunkSkyLightProvider) {
            if (LiveRepair.enabled) {
                if (!(field_44735 instanceof GenerationLightQueue) || !field_44735.isEmpty())
                    throw new AssertionError("expected initial increase queue");
                unbound$live = new LiveRepair(this, field_44735);
            }
            if (LiveRepair.verify) {
                field_44734 = new LiveRepair.Tap(field_44734, 0);
                field_44735 = new LiveRepair.Tap(field_44735, 1);
            }
        }''')
    restore = (worldgen/'GenerationLightRestore.java').read_text()
    serialization = (worldgen/'GenerationLightSerialization.java').read_text()
    serialization = change(serialization, '        byte[] copyBytes() {', '''        void stageInto(java.nio.ByteBuffer data) {
            if (layer.getClass() != ChunkNibbleArray.class || layer.isArrayUninitialized() || repeatedBottom) {
                data.put(1024, copyBytes());
            } else {
                // asByteArray cannot materialize a new array on this initialized native layer.
                data.put(1024, layer.asByteArray());
            }
        }

        byte[] copyBytes() {''')
    (out/'GenerationLightSerialization.java').write_text(serialization)
    if not disabled:
        restore = change(restore, '        if (domain == null || !domain.island(bottom)) return 0;', '''        if (domain == null || !domain.island(bottom)) return 0;
        var overlay = ((LiveRepair.Access)(Object)sky).unbound$repair();
        if (overlay != null) {
            int ready = overlay.prepare(chunk, bottom, geometry, domain, field);
            if (ready >= 0) return ready;
        }''')
    test = Path('src/test/java/dev/kyoki/unbound/worldgen/CanonicalWindowLightingTest.java').read_text()
    helpers = test[test.index('    private static LightingProvider domainSolve'):]
    setup = 'var lighting = new LightingProvider(new View(chunks), true, true);'
    helpers = change(helpers, setup, setup + ' GenerationLightColumns.configureWriters(lighting, true);')
    compare = (here.parent/'engine/EngineProbe.inc').read_text()
    compare = change(compare[compare.index('    private static void compare('):], 'base+272', 'base+80')
    compare = change(compare, 'base/16+16', 'base/16+4')
    probe = test[:test.index('class CanonicalWindowLightingTest')] + 'class RepairProbe {\n'
    probe += (here/'RepairProbe.inc').read_text() + compare + helpers
    for name, body in [('RepairProbe', probe), ('GenerationLightRestore', restore), ('LightQueueMixin', hook)]:
        (out/f'{name}.java').write_text(body)
    return out


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('parent', type=Path)
    parser.add_argument('--disabled', action='store_true')
    args = parser.parse_args()
    print(stage(args.parent, disabled=args.disabled))
