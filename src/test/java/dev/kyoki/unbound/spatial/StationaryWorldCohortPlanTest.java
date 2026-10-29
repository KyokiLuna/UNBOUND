package dev.kyoki.unbound.spatial;

import java.math.BigInteger;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real per-world data projection and complete-action validation, without native authority. */
final class StationaryWorldCohortPlanTest {
    private static SimulationOrigin origin(String space){return SimulationOrigin.zero(new SpaceId(space));}
    @Test void stationaryWorldRetainsExactHugeFrameAndLogicalPosition(){
        var huge=BigInteger.ONE.shiftLeft(4096).negate();var frame=new SimulationOrigin(new SpaceId("minecraft:the_end"),huge,huge.negate());
        var plan=RebasePlan.stationary(frame);var position=new PhysicalPosition(-13.25,73.5,31.75);var projected=plan.project(position);
        assertSame(frame,plan.before());assertSame(frame,plan.after());assertTrue(plan.stationaryMember());
        assertEquals(position,projected.physical());assertEquals(frame.toLogical(position),projected.logical());
    }
    @Test void oneSignedDiagonalWorldCanMoveWithBothOtherWorldsStationary(){
        var overworld=origin("minecraft:overworld");var nether=RebasePlan.stationary(origin("minecraft:the_nether"));var end=RebasePlan.stationary(origin("minecraft:the_end"));
        for(int sign:new int[]{-1,1}){var moving=new RebasePlan(overworld,overworld.shifted(sign*FrameConstants.SECTOR_BLOCKS,-sign*FrameConstants.SECTOR_BLOCKS),sign*FrameConstants.SECTOR_BLOCKS,-sign*FrameConstants.SECTOR_BLOCKS);assertDoesNotThrow(()->RebasePlan.requireMovingMember(List.of(moving,nether,end)));assertFalse(moving.stationaryMember());assertEquals(0,nether.deltaX());assertEquals(0,end.deltaZ());}
    }
    @Test void wholeStationaryOrEmptyActionStillRefusesBeforeCoordinatorAdmission(){
        assertThrows(IllegalArgumentException.class,()->RebasePlan.requireMovingMember(List.of()));
        assertThrows(IllegalArgumentException.class,()->RebasePlan.requireMovingMember(List.of(RebasePlan.stationary(origin("minecraft:overworld")),RebasePlan.stationary(origin("minecraft:the_nether")),RebasePlan.stationary(origin("minecraft:the_end")))));
        assertThrows(IllegalArgumentException.class,()->RebasePlan.requireMovingMember(null));
    }
    @Test void originalIndividualEmptyPlanRefusalAndFrameArithmeticRemainStrict(){
        var frame=origin("minecraft:overworld");assertThrows(IllegalArgumentException.class,()->new RebasePlan(frame,frame,0,0));
        assertThrows(IllegalArgumentException.class,()->new RebasePlan(frame,frame,FrameConstants.SECTOR_BLOCKS,0));
        assertThrows(IllegalArgumentException.class,()->new RebasePlan(frame,frame.shifted(FrameConstants.SECTOR_BLOCKS,0),FrameConstants.SECTOR_BLOCKS,0,true));
        assertThrows(IllegalArgumentException.class,()->RebasePlan.stationary(null));
    }
    @Test void eachDimensionCanBeTheOnlyMovingMemberInAnExplicitCompleteVector(){
        var origins=List.of(origin("minecraft:overworld"),origin("minecraft:the_nether"),origin("minecraft:the_end"));
        for(int selected=0;selected<origins.size();selected++){
            var plans=new java.util.ArrayList<RebasePlan>();for(int i=0;i<origins.size();i++){var frame=origins.get(i);plans.add(i==selected?new RebasePlan(frame,frame.shifted(-FrameConstants.SECTOR_BLOCKS,0),-FrameConstants.SECTOR_BLOCKS,0):RebasePlan.stationary(frame));}
            assertDoesNotThrow(()->RebasePlan.requireMovingMember(plans));assertEquals(1,plans.stream().filter(p->!p.stationaryMember()).count());
        }
    }
}
