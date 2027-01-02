"""Gate definitions. Source of truth for what gate.py runs; GATES.md is the human-readable twin.

`scripts/checks.py docs-sync` (meta-check M6) fails if the IDs here and in GATES.md differ.

Exit-code convention for every check command:
    0 = PASS, 1 = FAIL, 3 = TODO (not implemented / test not present yet).
A command whose first python script does not exist is reported as TODO. TODO counts as not passing.
"""

BUILD = "./gradlew build --no-daemon --console=plain"
GAMETEST = "python3 scripts/run_gametest.py"
C = "python3 scripts/checks.py"

# Phases whose completion also requires a human gate (acceptance/phaseN.md -> `STATUS: ACCEPTED`).
HUMAN_PHASES = {3, 5, 6, 7, 8}

# id, description, command (None = not implemented)
META = [
    ("M1", "Build green, all unit tests pass", BUILD),
    ("M2", "STATUS.md <= 150 lines", f"{C} status-cap"),
    ("M4", "Production JAR has no test-mod classes", f"{C} jar-clean"),
    ("M5", "No BigInteger narrowing in spatial/", f"{C} bigint-narrowing"),
    ("M6", "GATES.md and gate_defs.py agree", f"{C} docs-sync"),
    ("M7", "Previous phase passed (and accepted if human-gated)", None),  # filled per phase below
    ("M8", "No disabled/skipped tests", f"{C} no-disabled"),
]

PHASES = {
    0: [
        ("P0.1", "Toolchain pinned", f"{C} toolchain"),
        ("P0.2", "JUnit harness runs >= 1 test", f"{C} junit-count --min 1"),
        ("P0.3", "Headless GameTest boots a server and passes >= 1 test", f"{C} gametest-count --min 1"),
        ("P0.4", "/unbound unstick GameTests pass",
         f"{C} gametest-passed unstickKillsCaller unstickWorksWithoutCheats unstickCooldown"),
        ("P0.5", "LIMITS.md ledger complete with source citations", "python3 scripts/limits_scan.py --verify"),
        ("P0.6", "Gate runner self-test", "python3 scripts/gate.py --self-test"),
    ],
    1: [
        ("P1.1", "spatial imports only java.*", f"{C} spatial-pure"),
        ("P1.2", "Carried Tier-A tests green (>= 11 classes, >= 87 cases)", f"{C} junit-classes --pkg spatial --min 11 --min-cases 87"),
        ("P1.3", "Tier-D files absent from spatial/", f"{C} banned-files"),
        ("P1.4", "FrameConstants single source + invariants", f"{C} junit-passed FrameConstantsTest"),
        ("P1.5", "Magnitude round-trip fuzz 10^0..10^100", f"{C} junit-passed LogicalMagnitudeFuzzTest"),
        ("P1.6", "Vertical axis exact", f"{C} junit-passed VerticalAxisTest"),
        ("P1.7", "Canonical serialization + golden files", f"{C} junit-passed LogicalCodecGoldenTest"),
        ("P1.8", "Rebase plan algebra exact", f"{C} junit-passed RebasePlanAlgebraTest"),
    ],
    2: [
        ("P2.1", "Pager tier transitions", f"{C} junit-passed PagerTierTest"),
        ("P2.2", "Warm tier byte budget", f"{C} junit-passed WarmCacheBudgetTest"),
        ("P2.3", "Crash fuzz 1000 cases", "python3 scripts/crash_fuzz.py --cases 1000"),
        ("P2.4", "Pristine elision", f"{C} junit-passed PristineElisionTest"),
        ("P2.5", "Scale: 1M keys across +-10^30", "./gradlew slowTest --tests PagerScaleTest --no-daemon --console=plain"),
        ("P2.6", "Far edits persist across restarts (GameTest)", f"{C} gametest-passed edgeAtFarKeyPersists restartKeepsEdits"),
        ("P2.7", "Region files touched only by pager/", f"{C} pager-isolation"),
    ],
    3: [
        ("P3.1", "Position-bearing-state registry covers all vanilla types", f"{C} junit-passed PositionRegistryCoverageTest"),
        ("P3.2", "Rebase round trip checksum", f"{C} gametest-passed rebaseRoundTripChecksum"),
        ("P3.3", "100 random rebases invariant", f"{C} gametest-passed rebaseChaos100"),
        ("P3.4", "Reopen at nonzero frame", "python3 scripts/reopen_nonzero.py"),
        ("P3.5", "Fault injection at every rebase step", f"{C} gametest-passed rebaseFaultInjection && python3 scripts/rebase_kill.py"),
        ("P3.6", "Physical bound holds over 10^7-block walk", f"{C} gametest-passed physicalBoundHolds"),
        ("P3.7", "Vertical rebase while falling", f"{C} gametest-passed verticalRebaseFall"),
        ("P3.8", "Frame-edge jitter measured, D6 recorded", f"{C} decision-recorded D6"),
        ("P3.H", "Human gate", f"{C} human-gate 3"),
    ],
    4: [
        ("P4.1", "Generation frame-independent", f"{C} gametest-passed genFrameIndependent genStraddlingStructure genSavedPendingPostProcessing genSnapshotAwaitsNativeLight genRestoredLightRetainsNeighborEmission genFreshLightBatchRetainsMixedNativeNeighbors genNativeCompleteBandRetainsUnsavedLowerHalo genAmplifiedCompleteBandUsesNativeInitialization genProjectedBiomesSurviveCacheEvictionBeforeNoise genSparseLightSerialization genRestoredSkyRetainsNeighborLight genSkySerializationAfterColumnBecomesEmpty genPendingNeighborTicksRetainDelay"),
        ("P4.2", "Generation deterministic at 10^0..10^30", f"{C} gametest-passed genMagnitudes"),
        ("P4.3", "Superregion seam continuity", f"{C} junit-passed SeamContinuityTest && {C} gametest-passed genBorderOverlap"),
        ("P4.4", "Biome distribution near vs far", f"{C} junit-passed BiomeDistributionTest"),
        ("P4.5", "Structure density near vs far", f"{C} junit-passed StructureDensityTest"),
        ("P4.6", "Stronghold rings and native structure-start lookup", f"{C} junit-passed StrongholdRingTest StrongholdAdapterTest && {C} gametest-passed genStructureStarts"),
        ("P4.7", "Vertical strata default void", f"{C} gametest-passed genVerticalOverlap verticalStrataDefaultVoid pristineVoidElisionKeepsEdits pristineTerrainRegeneratesBesideEdits"),
        ("P4.8", "Far generation cost <= 1.10x near", "python3 scripts/gen_perf.py"),
    ],
    5: [
        ("P5.1", "Scalable exact travel and occupied return", f"{C} junit-passed ExactIntegerTest DyadicReferenceTest GridResidueTest RegionColdStoreTest CompactConversionTest StrongholdRingTest GenerationFrameProjectionTest GameplayPositionTest CanonicalTickMetadataTest CatchUpTimingTest CanonicalPageSimulationTest OldFrameWritesTest ParkedEntityTrackingTest FrameOwnershipTest FramePersistenceTest DimensionRoutingTest DensityOwnershipTest NestedDimensionTest StorageReopenTest AutomaticDimensionTest RuntimeWindowTest CheckerboardGenerationTest SingleBiomeEditorTest SuperflatPresetTest AutomaticFlatTest && {C} gametest-passed bigTeleportExact teleportCommandDispatch coordinatePasteTravel coordinatePasteIsolation exactInspectionDispatch vanillaVerticalTeleport logicalTravelRecoveryAtomic nearbyTravelSavesOnlyPlayerSnapshot logicalPlayerResidualSurvivesOccupiedRebase logicalNamedChartWalkingProgression logicalSignedBoundaryTravel logicalCompactCoordinateFull logicalCompactTallPresetFull logicalAutomaticNoiseFull logicalAutomaticParentFull logicalAutomaticShortFull logicalCheckerboardFull logicalTaggedCheckerboardFull logicalAutomaticFlatFull"),
        ("P5.2", "Exact HUD streams and clipboard ownership", f"{C} junit-passed LogicalHudPacketTest PagedValueStoreTest HudPageTransportTest HudPageReceiverWorkerTest HudStreamsTest ClientHudTest DimensionModeTest CoordinateClipboardTest ClipboardLifetimeTest InspectionClipboardTest InspectionArgumentTest InspectionCoordinateTest PasteSessionTest CoordinateUploadTest CoordinateTextTest CoordinatePasteTest ExactDecimalTest DebugCoordinateTextTest"
         f" && {C} junit-methods dev.kyoki.unbound.gameplay.PagedValueStoreTest"
         " valueBeyondOldOneMiBFieldLimitStreamsAcrossDurableReopen changedOrTruncatedContinuationFailsInsteadOfReturningAnotherValue"
         " referenceIsNotPublishedWhenWriterFails cycleDetectionStopsAtTheSamePageAndCannotBeBypassedByRetrying"
         " failedLookaheadNeverReleasesTheUncheckedPageToABulkReader"
         f" && {C} junit-methods dev.kyoki.unbound.spatial.CoordinatePasteTest"
         " megabyteClipboardRoundTripUsesBoundedVerificationScratch"
         " largeSelectionsMatchIndependentBytesWithoutIntermediateCommandCopies"
         " literalCopyMatchesSignedDecimalAtBothFormattingLimits"
         " signedCompactCommandsMatchIndependentEnvelopesAtBufferEdges"
         f" && {C} junit-methods dev.kyoki.unbound.client.ClipboardLifetimeTest"
         " cancelledAndSupersededCopiesSkipQueuedFormatting"
         " queuedWorkerDoesNotReadClientStateAndRechecksAfterFormatting"),
        ("P5.3", "Initial spawn safety and spawn/respawn/lodestone/map anchors at 10^12", f"{C} gametest-passed logicalInitialSpawnPrefersOpenSurface logicalAnchorsWrite logicalAnchorsFarAway logicalRecoveryCompassAfterRemoteDeathAndRespawn legacyPlayerReturnedVehicleUsesCurrentFrame poiRemoteFramePurgeClearsDerivedCaches"),
        ("P5.4", "Portal scaling exact, native travel and fire", f"{C} junit-passed PortalScalingTest EndArenaReadinessTest"
         f" && {C} junit-methods dev.kyoki.unbound.spatial.PortalScalingTest"
         " orderedNetherDivisionSharesEndpointsAndMatchesIndependentLongDivision"
         " orderedOverworldProductReusesDigitBoundariesAndPreservesBothSigns"
         " sparseEighthsCrossTheCompactSectorFoldWithExactOwners"
         " localRemaindersEnterTheFractionScanWithoutWholeDivision"
         f" && {C} junit-methods dev.kyoki.unbound.spatial.DecimalPowerTest"
         " binaryGridStepsMatchExpandedFloorsAndCanonicalTerms"
         " compactSectorEighthsStayWithinAllocationBudget"
         f" && {C} junit-methods dev.kyoki.unbound.spatial.ExactDecimalTest"
         " orderedDivisionPreservesCanonicalBytesAcrossGapsAndStableRemainders"
         " reverseProductsMatchSignedBytesAcrossCarryAndBorrowGaps"
         f" && {C} gametest-passed portalSearchPreload logicalPortalIgnition logicalScheduledFireSpread logicalPortalTravel logicalNetherScaleAtSymbolicDistance logicalEndFightLifecycle logicalEndGateways entityTransitWrite entityTransitVerify"),
        ("P5.5", "Void policy and mixed-chart recall", f"{C} junit-passed RecallLocationIndexTest LogicalProximityTest ExactPredicateRangesTest && {C} gametest-passed voidPolicy namedChartSafeGroundAndRecall"),
        ("P5.6", "Dimension baselines, sky islands and registered ores", f"{C} density-remap && {C} junit-passed NativeRingSearchTest NativeChartSamplingTest GenerationSeedPolicyTest GenerationStructureGridTest GenerationHaloTest GenerationAtlasTest PositionSeedKernelTest BiomeJitterSeedsTest PackagedDensityTest GenerationQuartCacheTest RawOffsetSamplesTest PaletteGuardTest GenerationPaletteCopyTest SectionPaletteNbtTest DryTerrainRegenerationTest PristineTerrainChunkTest FountainSearchTest DimensionGenerationProfileTest VanillaFeatureInventoryTest BoundedPatchTest PrivatePatchTest HugeFungusTest GenerationWritesNativeFeatureTest OreWritesTest OreBandGeometryTest OreBandWorkTest OreContributionTest NetherDeltasTest TwistingVinesTest VerticalTerrainTest VerticalTerrainInterpolationTest VerticalTerrainGenerationTest SkyIslandsTest LogicalBiomeQueriesTest CanonicalWindowStorageTest GenerationLightSerializationTest CanonicalLightingTest CanonicalWindowLightingTest CanonicalSavedLightTest"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.FeatureContributionTest"
         " freezingDiverseWriteBatchesAllocatesLessThanTheOldPositionArraysAlone"
         " largeSingleChunkIntentSharesItsOwnerAndExactStatesAcrossTheWholePhysicalHeight"
         " lateOwnerOrStateChangesCannotAliasEarlierEntries"
         " diverseOwnersKeepExactStateObjectsAndHostRulesOnBothSidesOfOverflow"
         " packedWritesOwnPhysicalCoordinatesAndPreserveFinalNativeOrderWithinTheSameBudget"
         " rejectedHostCannotOverwriteExistingMetadataOrScheduleItsOwnUpdates"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.FeatureRecipeCacheTest"
         " parallelOwnerRecipesRetainOrderedNativeChangesWithinTheSameByteBudget"
         " byteBudgetEvictsLeastRecentlyUsedRecipesBeforeTheUnchangedCountLimit"
         " rebuildingAnEvictedRecipePreservesNativeChangesQueuesAndExplicitRestoration"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.GenerationLightColumnsTest"
         " parkedLightSectionsDoNotAllocateEntriesOnEverySweep pendingLightKeepsReplacementsCancellationsAndRetainedSections"
         " pendingCursorMatchesNativeTraversalAndFallbacks"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.OreBandGeometryTest"
         " skyHostChecksAvoidUnusedDensityRows firstSkyBlockAfterHostAndBiomeQueriesMatchesOverlappingMixedWindow"
         " clippedSkyHostSearchMatchesIndependentColumnExtents overlappingPrivateOwnersReuseTheSameCorners"
         " privateColumnsMatchAcrossSignedSeamsHalosAndDistantBiomeReads"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.GenerationWritesNativeFeatureTest"
         " nativePrivateVeinsMatchPublicTargetsOnNestedFailureAndRetry privateVeinsKeepCustomIteratorCallbacks"
         " resetAfterEarlyHitAndIndependentNestedIteration privateOreShortcutsRequireKnownHooksOnTheLoadedFeature"
         f" && {C} junit-methods dev.kyoki.unbound.pager.mc.IslandLightGridTest"
         " sealedAndDaylitGroupsSkipScratchButKeepTheLastOpening signedRowsMissingNeighborsAndReusedMasksMatchIndependentGrid"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.GenerationLightQueueTest"
         " drainDoesNotCopyShrinkingLightQueues expansionChargesTheNewWorkOnlyAndReleasesItOnClear"
         " advancingWaveReusesConsumedPages bothEndsTrimAndSerializationPreservePendingWork"
         " leaveExistingOrThirdPartyQueuesIntact wrappingInterleavedPropagationMatchesNativeOrder"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.GenerationLightSerializationTest"
         " savingInitializedDarkSectionsDoesNotExpandTheLiveRows initializedSkySavesOwnTheirBytesAcrossLiveAndQueuedChanges"
         " 'queuedDarkSkySurvivesAPagerReopenBesideEditedLight(Path)'"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.CanonicalLightingTest"
         " uniformSnapshotsProjectIndependentInitializedLight"
         " deepExtensionQueuesIndependentCompactInitializedSkyIncludingBothHalos configuredDeepSkyStaysCompactThroughCanonicalSave"
         f" && {C} junit-methods dev.kyoki.unbound.worldgen.CanonicalWindowLightingTest"
         " mixedSealedAndOpenGroupsStayIndependentWhenAnOpeningMoves"
         " fullHeightIslandFloorsKeepSignedTopsAndClippedEditsAcrossRefresh"
         " emptyIslandSkyGroupsReadEachSectionOnceAndKeepExcludedRoofs"
         " logicalIslandGroupsHaveDaylightAndRespectNativeRoofEdits aRoofBeyondTheWindowShadesItsOwnLogicalGroup"
         " islandSourceRimMatchesNativeSkyAcrossUnevenNeighborRoofs blockedSweepLeavesIndirectSkyAloneAndKeepsTheLastDirectCell"
         f" && {C} junit-methods dev.kyoki.unbound.spatial.VerticalTerrainTest"
         " mixedSeamsAllocateOnlyReturnedSamplesAfterSeedWarmup signedSeamsMatchAnIndependentTwoTileBlendAtEveryBlock"
         f" && {C} gametest-passed genNativeRingDemand presetDefaultsDecode genSymbolicMagnitudeFull genEntityLogicalDimension genTemplateEntityFrameIndependent genDeepOverworldFull genUpperNetherFull genDefaultUpperFull genAmplifiedUpperFull genAmplifiedUpperNativeMobSpawns genRegisteredExtensionOreFull genRegisteredExtensionPatchFull genMineshaftLootContinuity pristineTerrainRegeneratesBesideEdits pristineVoidElisionKeepsEdits genEndVerticalVoidFull endBreakableFountainLifecycle canonicalBeaconSavedRoof canonicalBeaconBelowWindowBase canonicalBeaconNetherProceduralRoof canonicalBeaconAmplifiedProceduralRoof activeFixtureLeaseDoesNotExpire idleDimensionUnloadsRetire allDimensionsBaseline genNativePopulationRequestsLightOnlyOnDemand genNativeCompleteBandRetainsUnsavedLowerHalo genAmplifiedCompleteBandUsesNativeInitialization genProjectedBiomesSurviveCacheEvictionBeforeNoise && {C} nether-inventory"),
        ("P5.7", "Simulation catch-up after reload", f"{C} gametest-passed furnaceCatchUpMatchesNative cropCatchUpMatchesNativeDistribution catchUpAfterReload pendingPistonEventFollowsLogicalWindow genPendingNeighborTicksRetainDelay genSavedPendingPostProcessing"),
        ("P5.9", "D35 portal and sky island regressions across isolated saves", "python3 scripts/run_d35.py"),
        ("P5.8", "Matched generation timing and resource limits (D34)", "python3 scripts/gen_perf.py --vanilla-parity --release-target"),
        ("P5.10", "Continuous coordinate arithmetic, alignment and equality proofs (D46, D50)", None),
        ("P5.11", "Numerical boundary crossings and persistent gameplay (D47)", None),
        ("P5.12", "Automatic enrollment and world-generation compatibility (D48, D56)", None),
        ("P5.13", "Exact clipboard and coordinate parser round-trip (D49)", None),
        ("P5.H", "Human gate", f"{C} human-gate 5"),
    ],
    6: [
        ("P6.1", "Live translation without unload", f"{C} gametest-passed liveTranslationNoUnload"),
        ("P6.2", "Frame-shift packet idempotent/ordered", f"{C} junit-passed FrameShiftPacketTest"),
        ("P6.3", "Client continuity probe", "python3 scripts/client_probe.py"),
        ("P6.4", "Transient state survives rebase", f"{C} gametest-passed transientStateSurvivesRebase"),
        ("P6.5", "Sodium/Iris compatibility smoke", "python3 scripts/compat_smoke.py"),
        ("P6.H", "Human gate", f"{C} human-gate 6"),
    ],
    7: [
        ("P7.1", "Frame slot allocator", f"{C} junit-passed FrameSlotAllocatorTest"),
        ("P7.2", "Cluster merge and split", f"{C} gametest-passed clusterMergeSplit"),
        ("P7.3", "Player authority survives relog/reassignment", f"{C} gametest-passed playerAuthoritySurvives"),
        ("P7.4", "Independent far edits persist", f"{C} gametest-passed independentFarEdits"),
        ("P7.5", "Multiplayer smoke, 4 mock players, 30 min", "python3 scripts/mp_smoke.py"),
        ("P7.H", "Human gate", f"{C} human-gate 7"),
    ],
    8: [
        ("P8.1", "24h soak", "python3 scripts/soak.py --hours 24"),
        ("P8.2", "World-scale corruption fuzz", "python3 scripts/world_fuzz.py"),
        ("P8.3", "Performance budget vs vanilla", "python3 scripts/perf_budget.py"),
        ("P8.4", "User docs present", f"{C} docs-present"),
        ("P8.5", "Reproducible release build", f"{C} reproducible"),
        ("P8.H", "Human gate", f"{C} human-gate 8"),
    ],
}


def meta_for(phase: int):
    """Meta-checks for a phase; M7 knows which phase it guards."""
    out = []
    for cid, desc, cmd in META:
        if cid == "M7":
            cmd = f"{C} prior-gates {phase}"
        out.append((cid, desc, cmd))
    return out
