import ConditionalGrid
import TowerReduction

/- A sufficient height for binary towers. This theorem neither evaluates an
   unknown height nor gives an absolute coordinate identity. -/
namespace Unbound.TowerThreshold

open ConditionalGrid

theorem indexTranslation (i : Nat) : tower i = TowerReduction.tower 2 (i+1) := by
  induction i with
  | zero => rfl
  | succ i ih => rw [tower, TowerReduction.tower, ih]

-- Remove the last input and use its vacated value for the last output.
private theorem collision (n : Nat) (f : Nat → Nat) (bound : ∀ i ≤ n, f i < n) :
    ∃ a b, a < b ∧ b ≤ n ∧ f a = f b := by
  induction n generalizing f with
  | zero => have := bound 0 (by decide); omega
  | succ n ih =>
    by_cases hit : ∃ a ≤ n, f a = f (n+1)
    · obtain ⟨a,ha,same⟩ := hit
      exact ⟨a,n+1,by omega,by omega,same⟩
    have avoid (i : Nat) (hi : i ≤ n) : f i ≠ f (n+1) :=
      fun h => hit ⟨i,hi,h⟩
    let g := fun i => if f i = n then f (n+1) else f i
    have small (i : Nat) (hi : i ≤ n) : g i < n := by
      have := avoid i hi
      have := bound i (by omega)
      have := bound (n+1) (by omega)
      unfold g
      split <;> omega
    obtain ⟨a,b,hab,hb,same⟩ := ih g small
    refine ⟨a,b,hab,by omega,?_⟩
    have := avoid a (by omega)
    have := avoid b hb
    unfold g at same
    split at same <;> split at same <;> omega

-- Fold nonzero residues into m/2 bins, identifying opposite signs.
private theorem period (m : Nat) (hm : 2 ≤ m) :
    ∃ a q : Nat, a ≤ m/2 ∧ 0 < q ∧ q ≤ m/2 ∧ 2^(a+2*q) % m = 2^a % m := by
  let r := fun i : Nat => 2^i % m
  have lt (i : Nat) : r i < m := Nat.mod_lt _ (by omega)
  have step (i j : Nat) : r (i+j) = (r i * 2^j) % m := by
    unfold r
    rw [Nat.pow_add, Nat.mod_mul_mod]
  by_cases zero : ∃ a ≤ m/2, r a = 0
  · obtain ⟨a,ha,h⟩ := zero
    refine ⟨a,1,ha,by decide,by omega,?_⟩
    change r (a+2*1) = r a
    rw [step,h,Nat.zero_mul,Nat.zero_mod]
  let bin := fun i => min (r i) (m-r i) - 1
  have small (i : Nat) (hi : i ≤ m/2) : bin i < m/2 := by
    have := lt i
    unfold bin
    omega
  obtain ⟨a,b,hab,hb,h⟩ := collision (m/2) bin small
  let q := b-a
  have aq : a+q=b := by unfold q; omega
  refine ⟨a,q,by omega,by omega,by omega,?_⟩
  change r (a+2*q) = r a
  rw [show a+2*q=b+q by omega,step,← aq,step]
  have na : r a ≠ 0 := fun eq => zero ⟨a,by omega,eq⟩
  have nb : r b ≠ 0 := fun eq => zero ⟨b,hb,eq⟩
  have la := lt a
  have lb := lt b
  have either : r a = r b ∨ r a + r b = m := by unfold bin at h; omega
  rw [← step,aq]
  rcases either with eq | opposite
  · rw [← eq,← step,aq,eq]
  · have sum : ((r a * 2^q) % m + (r b * 2^q) % m) % m = 0 := by
      rw [← Nat.add_mod,← Nat.add_mul,opposite,Nat.mul_mod_right]
    rw [← step,aq,← step] at sum
    have bound := lt (b+q)
    have total := Nat.mod_add_div (r b + r (b+q)) m
    have pos : 0 < (r b + r (b+q))/m := Nat.div_pos (by
      apply Nat.le_of_not_lt
      intro below
      rw [Nat.mod_eq_of_lt below] at sum
      omega) (by omega)
    have cap : (r b + r (b+q))/m < 2 := (Nat.div_lt_iff_lt_mul (by omega)).2 (by omega)
    rw [show (r b + r (b+q))/m=1 by omega,Nat.mul_one] at total
    rw [← step]
    omega

private theorem lower (i : Nat) : 2^(i+1) ≤ tower i := by
  cases i with
  | zero => decide
  | succ i =>
    have h := TowerReduction.tall (a:=2) (by decide) (i+1)
    rw [tower, indexTranslation i]
    exact Nat.pow_le_pow_of_le (by decide) h

private theorem halves (k : Nat) : ∀ m i j : Nat, 0 < m → m < 2^(k+1) → k ≤ i → k ≤ j →
    tower i / 2 % m = tower j / 2 % m := by
  induction k with
  | zero =>
    intro m i j hm bound _ _
    rw [show m=1 by omega]
    rw [Nat.mod_one,Nat.mod_one]
  | succ k ih =>
    intro m i j hm bound hi hj
    by_cases one : m=1
    · rw [one,Nat.mod_one,Nat.mod_one]
    obtain ⟨a,q,ha,hq,cap,cert⟩ := period m (by omega)
    rw [Nat.pow_succ] at bound
    obtain ⟨i,rfl⟩ := Nat.exists_eq_succ_of_ne_zero (show i ≠ 0 by omega)
    obtain ⟨j,rfl⟩ := Nat.exists_eq_succ_of_ne_zero (show j ≠ 0 by omega)
    have same := ih q i j hq (by omega) (by omega) (by omega)
    have big (n : Nat) (hn : k ≤ n) : a < tower n :=
      Nat.lt_of_lt_of_le (show a < 2^(k+1) by omega)
        (Nat.le_trans (Nat.pow_le_pow_of_le (by decide) (by omega)) (lower n))
    have bi := big i (by omega)
    have bj := big j (by omega)
    have half (n : Nat) (hn : a < tower n) : tower (n+1)/2 = 2^(tower n-1) := by
      rw [tower,show tower n = (tower n-1)+1 by omega,Nat.pow_succ]
      simp
    rw [half i bi,half j bj]
    obtain ⟨x,hx⟩ := even i
    obtain ⟨y,hy⟩ := even j
    have join : tower i-1 + 2*q*(tower j/2/q) = tower j-1 + 2*q*(tower i/2/q) := by
      rw [Nat.mul_assoc,Nat.mul_assoc]
      have := Nat.mod_add_div (tower i/2) q
      have := Nat.mod_add_div (tower j/2) q
      omega
    rw [← TowerReduction.advance cert (show a ≤ tower i-1 by omega) (tower j/2/q),
        join,TowerReduction.advance cert (by omega)]

theorem stableHeight (m i j : Nat) (hm : 0 < m) (hi : m.log2 ≤ i) (hj : m.log2 ≤ j) :
    TowerReduction.tower 2 (i+1) % m = TowerReduction.tower 2 (j+1) % m := by
  rw [← indexTranslation,← indexTranslation]
  have same := halves m.log2 m i j hm (Nat.lt_log2_self) hi hj
  obtain ⟨x,hx⟩ := even i
  obtain ⟨y,hy⟩ := even j
  rw [show tower i = 2*(tower i/2) by omega,show tower j = 2*(tower j/2) by omega]
  rw [Nat.mul_mod, same, ← Nat.mul_mod]

example : tower 0 % 31 = tower 3 % 31 ∧ tower 2 % 31 ≠ tower 0 % 31 := by decide
#print axioms indexTranslation
#print axioms stableHeight
end Unbound.TowerThreshold
