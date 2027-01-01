import ConditionalGrid
import AffineGrid
import TowerReduction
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

-- Apply only to the modulus after lifting through every denominator.
theorem treeDivisor (n m : Nat) (hn : 3 ≤ n) (hm : m ∣ 3145728) :
    FriedmanOrderBridge.TREE n % m = 1048575 % m := by
  obtain ⟨w, hw, h⟩ := TREEn.friedman n hn
  have bound := TowerResidues.grow 250
  have size : 4 ≤ w - 3 := by omega
  rw [h, sameTower, ← Nat.mod_mod_of_dvd _ hm, candidate _ size]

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

-- An additional player fraction does not require a new TREE residue.
theorem scaledPageWithResidual (n : Nat) (hn : 3 ≤ n) (a b c e : Int) (he : 0 < e) :
    let x := (FriedmanOrderBridge.TREE n : Int)
    ((a*x+b)*e+c*8)/(8*e) % 1536 = ((a*4095+b)*e+c*8)/(8*e) % 1536 ∧
    ((a*x+b)*e+c*8) % (8*e) = ((a*4095+b)*e+c*8) % (8*e) := by
  have grid := treeAlignment n hn
  unfold aligned at grid
  apply Unbound.affineWithResidual _ _ _ _ _ _ _ _ (by decide) he (by decide)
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

-- The game paper starts at two. The modular evaluator starts at one.
theorem heightConvention (i : Nat) : CombReplay.tower i = TowerReduction.tower 2 (i+1) := by
  induction i with
  | zero => rfl
  | succ i ih => rw [CombReplay.tower, ih]; rfl

theorem fundedHeight : 3^27 ≤ CombReplay.tower 250 := by
  have lower := TowerResidues.grow 249
  have step := Nat.pow_le_pow_right (by decide : 0 < 2) (show 50 ≤ CombReplay.tower 249 by omega)
  rw [show 250 = 249 + 1 by decide, CombReplay.tower]
  exact Nat.le_trans (by decide : 3^27 ≤ 2^50) step

theorem reducedTree {t m k : Nat} (n : Nat) (hn : 3 ≤ n) (chain : TowerReduction.Chain 2 t m k)
    (size : k+t ≤ 3^27) :
    FriedmanOrderBridge.TREE n % m = (4*TowerReduction.tower 2 (3^27)-1) % m := by
  obtain ⟨w, hw, h⟩ := TREEn.friedman n hn
  rw [h, heightConvention]
  have large := fundedHeight
  have gt (i : Nat) : 0 < TowerReduction.tower 2 i :=
    Nat.lt_of_le_of_lt (Nat.zero_le i) (TowerReduction.tall (by decide) _)
  exact TowerResidues.sameLast (gt _) (gt _) (TowerReduction.stable (by decide) chain _ _ (by omega) size)

#print axioms reducedTree
#print axioms treeAlignment
#print axioms treeDivisor
#print axioms alternateAlignment
#print axioms scaledPage
#print axioms scaledPageWithResidual
#print axioms gridCannotIdentify
#print axioms small
#print axioms JointReview.common
#print axioms JointReview.boundary
end Unbound.ConditionalGrid
