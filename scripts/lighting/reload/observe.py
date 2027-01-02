"""Stage private reload observer on a copied class path. Never use timings for acceptance."""
from pathlib import Path
import hashlib,shutil,subprocess,json

def stage(ctrl,plan,reverse=False):
    out = ctrl/'private'
    out.mkdir()
    src=out/'src'
    src.mkdir()
    classes=Path('build/classes/java').resolve()
    for part in ('main','gametest'):
        shutil.copytree(classes/part,out/part)
    if reverse:
        path=Path("src/gametest/java/dev/kyoki/unbound/gametest/VanillaParityBenchmark.java")
        original=path.read_text()
        target='int[] coordinate = coordinate(reload ? reloadSourceMode : mode, settingIndex, sample);'
        assert original.count(target)==1
        (src/path.name).write_text(original.replace(target,target.replace("settingIndex, sample","settingIndex, reload && sample >= 16 ? 231 - sample : sample")))
    shutil.copy2(Path(__file__).parent/'Dense.java',src/'Dense.java')
    def alter(name,edits):
        path = Path('src/perf/java' if name.startswith('perf/') else 'src/main/java') / 'dev/kyoki/unbound' / (name+'.java')
        text = path.read_text()
        for old,new in edits:
            assert text.count(old)==1, (path,old)
            text=text.replace(old,new)
        (src/path.name).write_text(text)
    # Only this private copy of the server's measurement carries the counters.
    alter('perf/NativeGenerationProbe',[
        ('    private NativeGenerationProbe() { }','''    private NativeGenerationProbe() { }
    public static void decision(Object lighting, ChunkPos pos, String decision) {
        var m = active;
        if (m == null || m.lighting != lighting) return;
        String key = decision + (m.x == pos.x && m.z == pos.z ? "_target" : "_other");
        m.decisions.computeIfAbsent(key, ignored -> new AtomicLong()).incrementAndGet();
    }
    public static boolean watching(Object sky){var m=active;return m!=null && m.sky==sky;}
    public static void countDense(Object sky,String name,int n){
        var m=active;if(m==null || m.sky!=sky)throw new AssertionError("escaped measurement");
        m.decisions.computeIfAbsent(name,k->new AtomicLong()).addAndGet(n);
    }
    public static void popped(Object provider, boolean increasing, long position, long flags) {
        var m = active;
        if (m == null || (provider != m.sky && provider != m.block)) return;
        boolean target = net.minecraft.util.math.BlockPos.unpackLongX(position) >> 4 == m.x
                      && net.minecraft.util.math.BlockPos.unpackLongZ(position) >> 4 == m.z;
        int i = (provider == m.sky ? 0 : 4) + (increasing ? 0 : 2) + (target ? 0 : 1);
        m.pops.incrementAndGet(i);
        if (increasing && provider == m.sky) {
            int y=net.minecraft.util.math.BlockPos.unpackLongY(position);
            int band=y<320?0:1;
            int dx=(net.minecraft.util.math.BlockPos.unpackLongX(position)>>4)-m.x;
            int dz=(net.minecraft.util.math.BlockPos.unpackLongZ(position)>>4)-m.z;
            int r=Math.min(3,Math.abs(dx)+Math.abs(dz));
            int kind=(flags & 2048L)!=0 ? 0 : (flags&1024L)!=0 ? 1 : 2;
            m.zones.incrementAndGet((band*4+r)*3+kind);
            m.levels.incrementAndGet((int)flags&15);
        }
    }
    public static void repairs(Object lighting, ChunkPos pos, int n) {
        var m = active;
        if (m == null || m.sky != lighting) return;
        String key = m.x==pos.x && m.z==pos.z ? "_target":"_other";
        m.decisions.computeIfAbsent("islandScans"+key, ignored -> new AtomicLong()).incrementAndGet();
        m.decisions.computeIfAbsent("islandChanges"+key, ignored -> new AtomicLong()).addAndGet(n);
    }'''),
        ('        final ServerWorld world;', '''        final ServerWorld world;
        final Object lighting, sky, block;
        final ConcurrentHashMap<String, AtomicLong> decisions = new ConcurrentHashMap<>();
        final java.util.concurrent.atomic.AtomicLongArray zones=new java.util.concurrent.atomic.AtomicLongArray(24), levels=new java.util.concurrent.atomic.AtomicLongArray(16);
        final java.util.concurrent.atomic.AtomicLongArray pops = new java.util.concurrent.atomic.AtomicLongArray(8);'''),
        ('this.world = world;', '''var provider = world.getChunkManager().getLightingProvider();
            lighting=provider; sky=provider.get(net.minecraft.world.LightType.SKY);
            block=provider.get(net.minecraft.world.LightType.BLOCK);
            this.world = world;'''),
        ('            return result;\n        }\n\n        private static JsonObject addresses', '''            var diag=new JsonObject();
            decisions.forEach((key,value) -> diag.addProperty(key,value.get()));
            for (int i=0;i<8;i++) diag.addProperty((i<4?"sky":"block")+((i&2)==0?"Plus":"Minus")+((i&1)==0?"_target":"_other"),pops.get(i));
            for (int i=0;i<24;i++) diag.addProperty((i<12?"low":"high")+((i/3)%4)+(i%3==0?"source":i%3==1?"trivial":"complex"),zones.get(i));
            for (int i=0;i<16;i++) diag.addProperty("L"+i,levels.get(i));
            result.add("light_diag",diag);
            return result;
        }

        private static JsonObject addresses''')])
    prefix = 'dev.kyoki.unbound.perf.NativeGenerationProbe.'
    def decision(key): return prefix+'decision(lighting, chunk.getPos(), "'+key+'");'
    alter('worldgen/mixin/ChunkStatusFeatureBarrierMixin',[
        ('        if (context == null) return lighting.light(chunk, excludeBlocks);',
         '        '+prefix+'decision(lighting, chunk.getPos(), (context == null ? "absent" : GenerationLightRestore.loading() ? "load" : "generate") + (excludeBlocks ? "Saved" : "Solve"));\n        if (context == null) return lighting.light(chunk, excludeBlocks);')])
    alter('pager/mc/CanonicalSavedLight',[
        ('if (lease == null) { GenerationLightRestore.', 'if (lease == null) { '+decision('noLease')+' GenerationLightRestore.'),
        ('if (fence == null) {', 'if (fence == null) { '+decision('noFence')),
        ('if (!reusable) repair.run();','if (!reusable) { '+decision('failedCheck')+' repair.run(); } else '+decision('reused'))])
    alter('worldgen/GenerationLightRestore',[
        ('        return queued;', '        '+prefix+'repairs(sky, chunk, queued);\n        return queued;'),
        ('        return skyEdges;', '        '+prefix+'decision(lighting, chunk, scan != null ? "projected" : "repaired");\n        return skyEdges;')])
    alter('worldgen/GenerationLightQueue',[
        ('    private int count;', '''    private int count;
    public Object engine;
    public boolean increasing, nextFlag; public long recordedPos;'''),
        ('        long value = array[start++];','''        long value = array[start++];
        if (!nextFlag) recordedPos = value; else if (engine != null) '''+prefix+'''popped(engine, increasing, recordedPos, value);
        nextFlag = !nextFlag;''')])
    alter('worldgen/mixin/LightQueueMixin',[
        ('        field_44735 = GenerationLightQueue.install(field_44735);','''        field_44735 = GenerationLightQueue.install(field_44735);
        if (field_44734 instanceof GenerationLightQueue q) q.engine = this;
        if (field_44735 instanceof GenerationLightQueue q) { q.engine=this; q.increasing=true; }''')])
    p=src/'GenerationLightQueue.java'
    text=p.read_text()
    for needle,after in [
        ('    private int count;', (Path(__file__).parent/'queue.inc').read_text()+'    private int count;'),
        ('        tail.words[end++] = value;', '        if(dense!=null)dense.append(value);\n        tail.words[end++] = value;'),
        ('        nextFlag = !nextFlag;', '        if(nextFlag)trace(recordedPos,value);\n        nextFlag = !nextFlag;'),
        ('    @Override public int size()', '    @Override public boolean isEmpty(){if(count==0 && dense!=null && dense.advance())throw new AssertionError("partial source");return count==0;}\n    @Override public int size()')]:
        assert text.count(needle)==1,needle
        text=text.replace(needle,after)
    p.write_text(text)
    def update(name,*edits):
        path=src/(name+'.java')
        text=path.read_text()
        for old,new in edits:
            assert text.count(old)==1,(name,old)
            text=text.replace(old,new)
        path.write_text(text)
    here=Path(__file__).parent
    update('NativeGenerationProbe',
        ('    public static boolean watching', (here/'hashes.inc').read_text()+'    public static boolean watching'),
        ('        final Object lighting, sky, block;', (here/'measure.inc').read_text()+'        final Object lighting, sky, block;'),
        ('        boolean target = net.', '        if(provider==m.sky)m.record(increasing?1:2,position,flags);\n        boolean target = net.'),
        ('            this.world = world;', '            skyStore=((net.minecraft.world.chunk.light.ChunkLightProvider<?,?>)sky).lightStorage;\n            this.world = world;'),
        ('            result.add("light_diag",diag);', '            result.add("light_diag",diag); exportDigest(result);'))
    update('LightQueueMixin',
        ('implements GenerationLightQueue.Access {', '''implements GenerationLightQueue.Access, dev.kyoki.unbound.worldgen.Dense.Access {
    @Override public GenerationLightQueue unbound$directQueue() {
        return field_44735 instanceof GenerationLightQueue queue ? queue : null;
    }'''))
    alter('pager/mc/mixin/CanonicalSkyDomainProviderMixin',[
        ('    private void unbound$darkIncreases(long position, long flags, int light, CallbackInfo ci) {',
         '''    private void unbound$darkIncreases(long position, long flags, int light, CallbackInfo ci) {
        if (flags==3071L && dev.kyoki.unbound.worldgen.Dense.take(this,position,flags,light)){ci.cancel();return;}''')])
    alter('worldgen/mixin/LightStorageNotificationsMixin',[
        ('    @Shadow @Final protected LongSet notifySections;', '''    @Shadow @Final protected LongSet notifySections;
    @org.spongepowered.asm.mixin.injection.Inject(method="set",at=@At("HEAD"))
    private void unbound$recordSet(long p,int v,org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci){
        dev.kyoki.unbound.perf.NativeGenerationProbe.changed(this,p,v);
    }'''),
        ('        unbound$notifications.cleared();','        '+prefix+'published(this,sections);\n        unbound$notifications.cleared();')])
    launch=Path(next(arg[1:] for arg in plan['command'] if arg.startswith('@')))
    assert launch.parent == ctrl/'launch-inputs'
    cfg=launch.parent/'launch.cfg'
    fmt=launch.read_text().splitlines()
    assert fmt[0]=='-classpath' and len(fmt)==2
    cp=fmt[1]
    command=['javac','-J-Xmx256m','--release','17','-proc:none','-cp',cp,'-d',str(out/'compiled'),*map(str,src.glob('*.java'))]
    with (out/'compile.log').open('w') as log:subprocess.run(command,stdout=log,stderr=subprocess.STDOUT,check=True)
    hashes={}
    for file in (out/'compiled').rglob('*.class'):
        dest=file.relative_to(out/'compiled')
        part='gametest' if 'perf' in dest.parts or 'gametest' in dest.parts else 'main'
        assert (out/part/dest).is_file() or dest.name in ['Dense.class','Dense$Access.class'],dest
        shutil.copy2(file,out/part/dest)
        hashes[str(dest)]=hashlib.sha256(file.read_bytes()).hexdigest()
    for file in [launch,cfg]:
        text=file.read_text()
        for part in ('main','gametest'):
            assert text.count(str(classes/part))==1,file
            text=text.replace(str(classes/part),str(out/part))
        (out/(file.name+'.original')).write_bytes(file.read_bytes())
        file.write_text(text)
        hashes[str(file)]=hashlib.sha256(file.read_bytes()).hexdigest()
    (out/'observed.json').write_text(json.dumps(dict(command=command,hashes=hashes),indent=2))
