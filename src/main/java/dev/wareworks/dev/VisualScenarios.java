package dev.wareworks.dev;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;

/** The visual test scenarios by name. Add new scenarios here. */
final class VisualScenarios {
    private static final Map<String, Supplier<VisualScenario>> SCENARIOS = Map.ofEntries(
            Map.entry(AisleVisualScenario.NAME, AisleVisualScenario::new),
            Map.entry(CranePosesVisualScenario.NAME, CranePosesVisualScenario::new),
            Map.entry(CornerVisualScenario.NAME, CornerVisualScenario::new),
            Map.entry(CombVisualScenario.NAME, CombVisualScenario::new),
            Map.entry(CranesVisualScenario.NAME, CranesVisualScenario::new),
            Map.entry(HomeVisualScenario.NAME, HomeVisualScenario::new),
            Map.entry(BlocksVisualScenario.NAME, BlocksVisualScenario::new),
            Map.entry(BaysVisualScenario.NAME, BaysVisualScenario::new),
            Map.entry(FiltersVisualScenario.NAME, FiltersVisualScenario::new),
            Map.entry(FilterClicksVisualScenario.NAME, FilterClicksVisualScenario::new),
            Map.entry(PrioritiesVisualScenario.NAME, PrioritiesVisualScenario::new),
            Map.entry(PortsVisualScenario.NAME, PortsVisualScenario::new),
            Map.entry(CollectVisualScenario.NAME, CollectVisualScenario::new),
            Map.entry(CollectLoopVisualScenario.NAME, CollectLoopVisualScenario::new),
            Map.entry(RobustnessVisualScenario.NAME, RobustnessVisualScenario::new),
            Map.entry(RestartPowerVisualScenario.NAME, RestartPowerVisualScenario::plain),
            Map.entry(RestartPowerVisualScenario.NAME_STALE, RestartPowerVisualScenario::stale),
            Map.entry(RestartPowerVisualScenario.NAME_LATE, RestartPowerVisualScenario::late),
            Map.entry(ChunkLoadingVisualScenario.NAME, ChunkLoadingVisualScenario::new),
            Map.entry(PonderVisualScenario.NAME, PonderVisualScenario::new),
            Map.entry(TerminalVisualScenario.NAME, TerminalVisualScenario::new),
            Map.entry(ChecklistVisualScenario.NAME, ChecklistVisualScenario::new),
            Map.entry(ListTableVisualScenario.NAME, ListTableVisualScenario::new),
            Map.entry(FluidRequestVisualScenario.NAME, FluidRequestVisualScenario::new),
            Map.entry(StockKeeperVisualScenario.NAME, StockKeeperVisualScenario::new),
            Map.entry(StockRulesVisualScenario.NAME, StockRulesVisualScenario::new),
            Map.entry(RestockVisualScenario.NAME, RestockVisualScenario::new),
            Map.entry(ChainVisualScenario.NAME, ChainVisualScenario::new),
            Map.entry(DisplayVisualScenario.NAME, DisplayVisualScenario::new),
            Map.entry(PackagesVisualScenario.NAME, PackagesVisualScenario::new),
            Map.entry(DoorVisualScenario.NAME, DoorVisualScenario::new),
            Map.entry(ShowcaseVisualScenario.NAME, ShowcaseVisualScenario::new),
            Map.entry(ArmVisualScenario.NAME, ArmVisualScenario::new),
            Map.entry(TooltipsVisualScenario.NAME, TooltipsVisualScenario::new),
            Map.entry(CraftVisualScenario.NAME, CraftVisualScenario::new),
            Map.entry(JeiVisualScenario.NAME, JeiVisualScenario::new),
            Map.entry(PatternJeiVisualScenario.NAME, PatternJeiVisualScenario::new),
            Map.entry(FeederVisualScenario.NAME, FeederVisualScenario::new),
            Map.entry(FluidPatternVisualScenario.NAME, FluidPatternVisualScenario::new),
            Map.entry(FilterCellVisualScenario.NAME, FilterCellVisualScenario::new),
            Map.entry(PatternStripVisualScenario.NAME, PatternStripVisualScenario::new),
            Map.entry(HandTruckVisualScenario.NAME, HandTruckVisualScenario::new),
            Map.entry(RemoteVisualScenario.NAME, RemoteVisualScenario::new),
            Map.entry(OptimizerVisualScenario.NAME, OptimizerVisualScenario::new),
            Map.entry(ListDeskVisualScenario.NAME, ListDeskVisualScenario::new),
            Map.entry(ListDeskJeiVisualScenario.NAME, ListDeskJeiVisualScenario::new),
            Map.entry(RequesterVisualScenario.NAME, RequesterVisualScenario::new),
            Map.entry(RequesterMakeVisualScenario.NAME, RequesterMakeVisualScenario::new),
            Map.entry(BayUpgradeVisualScenario.NAME, BayUpgradeVisualScenario::new),
            Map.entry(RoboBeeVisualScenario.NAME, RoboBeeVisualScenario::new),
            Map.entry(SelectorVisualScenario.NAME, SelectorVisualScenario::new),
            Map.entry(SelectorRemoteVisualScenario.NAME, SelectorRemoteVisualScenario::new),
            Map.entry(PackageModeVisualScenario.NAME, PackageModeVisualScenario::new),
            Map.entry(CraneDoorClimateVisualScenario.NAME, CraneDoorClimateVisualScenario::new),
            Map.entry(CraneDoorVisualScenario.NAME, CraneDoorVisualScenario::new),
            Map.entry(CraneLightsVisualScenario.NAME, CraneLightsVisualScenario::new),
            Map.entry(CraneTankVisualScenario.NAME, CraneTankVisualScenario::new),
            Map.entry(CranePairVisualScenario.NAME, CranePairVisualScenario::new),
            Map.entry(FluidIoVisualScenario.NAME, FluidIoVisualScenario::new),
            Map.entry(FluidFillingVisualScenario.NAME, FluidFillingVisualScenario::new),
            Map.entry(FluidWorldShowcaseScenario.NAME, FluidWorldShowcaseScenario::new),
            Map.entry(FluidResultVisualScenario.NAME, FluidResultVisualScenario::new),
            Map.entry(FluidRestockVisualScenario.NAME, FluidRestockVisualScenario::new),
            Map.entry(FluidMakeVisualScenario.NAME, FluidMakeVisualScenario::new),
            Map.entry(SelectorFluidVisualScenario.NAME, SelectorFluidVisualScenario::new),
            Map.entry(SelectorOutletVisualScenario.NAME, SelectorOutletVisualScenario::new),
            Map.entry(ArmDedicatedServerScenario.NAME, ArmDedicatedServerScenario::new));

    private VisualScenarios() {
    }

    static Optional<VisualScenario> byName(String name) {
        Supplier<VisualScenario> factory = SCENARIOS.get(name);
        return factory == null ? Optional.empty() : Optional.of(factory.get());
    }

    static Set<String> names() {
        return new TreeSet<>(SCENARIOS.keySet());
    }
}
