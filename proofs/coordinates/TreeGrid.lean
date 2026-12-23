import ConditionalGrid
import AffineGrid
import JointReview
import FiniteCalibration

/- Bridge the independently checked grid theorem to the v1 distribution.
   Import only objects rebuilt from the audited archive. -/
namespace Unbound.ConditionalGrid

theorem sameTower (i : Nat) : CombReplay.tower i = tower i := by
  induction i with
  | zero => rfl
  | succ n ih => rw [CombReplay.tower, tower, ih]

theorem fromHeight (x w : Nat) (hw : CombReplay.tower 250 ≤ w)
    (h : x = 4 * CombReplay.tower (w - 3) - 1) : aligned (x : Int) := by
  have bound := TowerResidues.grow 250
  have size : 4 ≤ w - 3 := by omega
  rw [h, sameTower]
  exact towerAlignment _ size

theorem treeAlignment (n : Nat) (hn : 3 ≤ n) :
    aligned (FriedmanOrderBridge.TREE n : Int) := by
  obtain ⟨w, hw, h⟩ := TREEn.friedman n hn
  exact fromHeight _ w (Nat.le_trans (Nat.le_add_right _ 3) hw) h

theorem alternateAlignment (n : Nat) (hn : 3 ≤ n) :
    aligned (FriedmanOrderBridge.TREE n : Int) := by
  obtain ⟨w, hw, h⟩ := AllTreeArithmetic.orderIdentity n hn
  exact fromHeight _ w hw h

-- For a signed multiplier a and numerator offset b, project through a
-- division by eight without losing the fractional remainder at a page.
theorem scaledPage (n : Nat) (hn : 3 ≤ n) (a b : Int) :
    let x := (FriedmanOrderBridge.TREE n : Int)
    (a*x+b)/8 % 1536 = (a*4095+b)/8 % 1536 ∧ (a*x+b) % 8 = (a*4095+b) % 8 := by
  have grid := treeAlignment n hn
  unfold aligned at grid
  apply Unbound.affinePhase _ _ _ _ _ _ (by decide) (by decide)
  change (FriedmanOrderBridge.TREE n : Int) % 12288 = 4095
  exact grid.2.2.2.2.2.2.2.2.1

-- The game values are distinct even though ALL twenty signed tests match.
theorem gridCannotIdentify :
    FriedmanOrderBridge.TREE 3 < FriedmanOrderBridge.TREE 4 ∧
    aligned (FriedmanOrderBridge.TREE 3 : Int) ∧ aligned (FriedmanOrderBridge.TREE 4 : Int) :=
  ⟨JointReview.strict (by decide), treeAlignment 3 (by decide), alternateAlignment 4 (by decide)⟩

theorem small : FriedmanOrderBridge.TREE 1 = 1 ∧ FriedmanOrderBridge.TREE 2 = 3 := by
  rw [FriedmanOrderBridge.TREE_eq_native, FriedmanOrderBridge.TREE_eq_native]
  exact ⟨FiniteCalibration.TREE_one, SmallTreeCalibration.TREE_two⟩

#print axioms treeAlignment
#print axioms alternateAlignment
#print axioms scaledPage
#print axioms gridCannotIdentify
#print axioms small
#print axioms JointReview.common
#print axioms JointReview.boundary
end Unbound.ConditionalGrid
