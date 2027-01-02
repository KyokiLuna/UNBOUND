"""Stage a single-threaded D146 probe outside the mod. Run from the repo root."""
import argparse
from pathlib import Path
import tempfile

src = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('directory', type=Path, help='existing disposable evidence directory')
parser.add_argument("--spans", action="store_true", help="stage the D155 private increase FIFO")
args = parser.parse_args()
out = Path(tempfile.mkdtemp(prefix='engine-', dir=args.directory))


def change(source, old, new):
    if source.count(old) != 1:
        raise ValueError(f'check source against the probe before replacing {old!r}')
    return source.replace(old, new)


base=Path("src/main/java/dev/kyoki/unbound/pager/mc/SkyIslandLight.java").read_text()
base=change(base,'    public interface Tracked {','''    public interface Sweep {
        int calls();
        void emit(ChunkLightProvider<?,?> provider, ChunkPos pos, ChunkNibbleArray output,
                  int[] floors, int group, int bottom, boolean first);
    }
    public static Sweep trial;
    public static long[] events;
    public static int size;
    public static void enqueue(ChunkLightProvider<?,?> provider, long pos, long bits) {
        if (events != null) {
            events[size++]=pos;
            events[size++]=bits;
        }
        provider.method_51566(pos,bits);
    }

    public interface Tracked {''')
base=change(base,'provider.method_51566(BlockPos.asLong(', 'enqueue(provider,BlockPos.asLong(')
trial=change(base,'        int previousGroup =','''        boolean first = true;
        int sources = 0;
        int previousGroup =''')
trial=change(trial,'                previousGroup = group;','''                first = true;
                sources = 0;
                previousGroup = group;''')
trial=change(trial,'                    highest = IslandLightGrid.highest(group, row, n, s, w, e);','''                    if (trial != null) {
                        if (row == null) sources = 256;
                        else for (int cutoff : row) if (cutoff <= y + 15) sources++;
                    }
                    highest = IslandLightGrid.highest(group, row, n, s, w, e);''')
trial=change(trial,'            emitMixed(provider, pos, output, floors, group, y);','''            if (trial != null && sources >= 2 && domain.island(y)) {
                trial.emit(provider, pos, output, floors, group, y, first);
                first = false;
            } else emitMixed(provider, pos, output, floors, group, y);''')

# Use the actual domain helper, geometry and edits. Install the logical server's
# queue and sharded column configuration on both independent providers.
test = Path('src/test/java/dev/kyoki/unbound/worldgen/CanonicalWindowLightingTest.java').read_text()
imports = test[:test.index('class CanonicalWindowLightingTest')]
helpers = test[test.index('    private static LightingProvider domainSolve'):]
setup = 'var lighting = new LightingProvider(new View(chunks), true, true);'
helpers = change(helpers, setup, setup + ' GenerationLightColumns.configureWriters(lighting, true);')
data = imports + 'class EngineProbe {\n' + (src / 'EngineProbe.inc').read_text() + helpers
if args.spans:
    # Disposable named overlay. Wrap the increase FIFO only at construction
    # of the second SKY provider. Record its actual drained prefix, before
    # any work enqueued in response can reach the head.
    queue = (src.parent / 'transfer/SkySpanQueue.java').read_text()
    queue = change(queue, '    @Override public long dequeueLong() {', '''    public static long[] capture;
    public static int used, limit, batches;
    @Override public long dequeueLong() {
        long value = readWord();
        if (capture != null && used < limit) capture[used++] = value;
        return value;
    }

    private long readWord() {''')
    queue = change(queue, '        ready = size();', '        batches++;\n        ready = size();')
    hook = Path('src/main/java/dev/kyoki/unbound/worldgen/mixin/LightQueueMixin.java').read_text()
    hook = change(hook, 'import dev.kyoki.unbound.worldgen.GenerationLightQueue;', '''import dev.kyoki.unbound.worldgen.GenerationLightQueue;
import dev.kyoki.unbound.worldgen.SkySpanQueue;
import dev.kyoki.unbound.pager.mc.SkyIslandLight;
import net.minecraft.world.chunk.light.ChunkSkyLightProvider;''')
    hook = change(hook, 'implements GenerationLightQueue.Access {', '''implements GenerationLightQueue.Access, SkySpanQueue.Access {
    @Override public SkySpanQueue unbound$spans() { return (SkySpanQueue) field_44735; }''')
    hook = change(hook, '        field_44735 = GenerationLightQueue.install(field_44735);', '''        field_44735 = GenerationLightQueue.install(field_44735);
        if (SkyIslandLight.trial != null && (Object)this instanceof ChunkSkyLightProvider)
            field_44735 = new SkySpanQueue((GenerationLightQueue)field_44735);''')
    worker = (src / 'SkyGroup.java').read_text()
    worker = 'import dev.kyoki.unbound.worldgen.SkySpanQueue;\n' + worker
    worker = change(worker, '        for(int i=0;i<count;i++){', '''        if (!borrowed) throw new AssertionError("expected D150 borrow");
        if (count >= 2) {
            ((SkySpanQueue.Access)provider).unbound$spans().spans(
                    BlockPos.asLong(pos.getStartX(), y, pos.getStartZ()), batch, events, count);
            return;
        }
        for(int i=0;i<count;i++){''')
    data = change(data, '                SkyIslandLight.events=events[v];', '''                int batches = SkySpanQueue.batches;
                if (v == 0) SkyIslandLight.events=events[v];
                else {
                    SkySpanQueue.capture = events[v];
                    SkySpanQueue.limit = size[0];
                    SkySpanQueue.used = 0;
                }''')
    data = change(data, '                publish(pair[v]);', '''                publish(pair[v]);
                if (v == 1) {
                    SkySpanQueue.capture = null;
                    size[v] = SkySpanQueue.used;
                    if (kind == 0 || kind == 3) {
                        assertTrue(SkySpanQueue.batches > batches, "no compressed queue writes");
                        System.out.println("SPANS drained=" + size[v] / 2);
                    }
                }''')

exact = change(data, 'for(int i=-32;i<64;i++)', 'for(int i=0;i<2;i++)')
for name, java, probe in [('red', base, data), ('trial', trial, data), ('exact', trial, exact)]:
    dest = out / name
    dest.mkdir()
    if args.spans:
        (dest / "SkySpanQueue.java").write_text(queue)
        (dest / "SkyGroup.java").write_text(worker)
        (dest / "LightQueueMixin.java").write_text(hook)
    (dest / 'SkyIslandLight.java').write_text(java)
    (dest / 'EngineProbe.java').write_text(probe)
print(out)
