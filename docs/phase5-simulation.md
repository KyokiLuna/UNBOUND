# Phase 5 frozen simulation

Catch-up uses elapsed **world simulation ticks**. Closing Minecraft does not advance the world's clock.
A chunk records its last actual native random/block simulation tick and the random-tick rate used at
that tick. Only chunks containing catch-up work persist this metadata; never-ticked generation
snapshots remain unchanged. Reloaded block entities wait until catch-up activation finishes, because
vanilla can otherwise register their tickers before its complete chunk-neighborhood activation future.

Furnaces, blast furnaces and smokers execute the native `AbstractFurnaceBlockEntity.tick` transition.
The implementation skips intervals in which only fuel and cook counters change; recipe completion,
fuel consumption, container remainders, output limits and recipe bookkeeping remain native. The
independent native-control test compares every saved field at ten boundary/duration values. The live
far-region unload/reload test allows at most two ticks of activation-order difference.

Age-based farm plants use their native `randomTick` growth rules, current light and current substrate.
Supported plants are wheat, carrots, potatoes, beetroot, nether wart, cocoa and sweet berries. Empty
random choices are skipped with geometric sampling at the saved random-tick rate. This is stochastic
catch-up under the environment present at reload, not reconstruction of historical weather or changes
in neighboring farms. It does not apply fertilizer or grow a plant by an arbitrary number of stages.
A separate native-control check compares 768 continuously ticked plants with 768 frozen plants over
10,000 ticks at ordinary random-tick speed 3; maximum CDF distance is 0.15 and mean age difference is
at most 0.35 stages. The live persistence fixture also checks nine mature plants after a long enough
gap at speed 4,096. Other random-ticking systems, including tree growth, sugar cane/cactus columns,
fire, leaf decay and spreading blocks, retain frozen behavior.

Scheduled block/fluid timers retain their actual saved absolute deadlines. Native delays are decoded
against the save's `LastUpdate`, rather than the separate last-simulation timestamp. Already overdue
timers execute on the next eligible native world tick after activation. This preserves native queue
membership, priority and order, including very long absences. It does not replay entire historical
redstone networks or chains of fluid callbacks. The persistence fixture checks an elapsed redstone
lamp deadline within two native ticks and ensures repeated chunk activation does not apply catch-up
a second time.
