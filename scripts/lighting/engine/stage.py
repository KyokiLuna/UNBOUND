"""Stage a single-threaded D146 probe outside the mod. Run from the repo root."""
import argparse
from pathlib import Path
import tempfile

src = Path(__file__).resolve().parent
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('directory', type=Path, help='existing disposable evidence directory')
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
trial=change(trial,'                    lowestSource = Math.min(lowestSource, value);','''                    if (trial != null && value <= y + 15) sources++;
                    lowestSource = Math.min(lowestSource, value);''')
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
exact = change(data, 'for(int i=-32;i<64;i++)', 'for(int i=0;i<2;i++)')
for name, java, probe in [('red', base, data), ('trial', trial, data), ('exact', trial, exact)]:
    dest = out / name
    dest.mkdir()
    (dest / 'SkyIslandLight.java').write_text(java)
    (dest / 'EngineProbe.java').write_text(probe)
print(out)
