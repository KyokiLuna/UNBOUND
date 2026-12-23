import Std

/- An executable power-period check suffices even if the base is not a unit.
   Rank zero below denotes ONE up arrow. -/
namespace Unbound.TowerReduction

theorem advance {a t p m : Nat} (certificate : a^(t+p) % m = a^t % m)
    {x : Nat} (hx : t ≤ x) (k : Nat) : a^(x+p*k) % m = a^x % m := by
  induction k with
  | zero => simp
  | succ k ih =>
    let rest := x+p*k-t
    have split : x+p*k=t+rest := by unfold rest; omega
    calc
      _ = a^((t+p)+rest) % m := by rw [Nat.mul_succ, ← Nat.add_assoc, split]; congr 2; omega
      _ = a^(t+rest) % m := by
        rw [Nat.pow_add, Nat.pow_add a t rest, Nat.mul_mod, certificate, ← Nat.mul_mod]
      _ = _ := by rw [← split]; exact ih

theorem certified {a t p m x y : Nat} (certificate : a^(t+p) % m = a^t % m)
    (hx : t ≤ x) (hy : t ≤ y) (same : x%p=y%p) : a^x % m = a^y % m := by
  have sx := Nat.mod_add_div x p
  have sy := Nat.mod_add_div y p
  have join : x+p*(y/p)=y+p*(x/p) := by omega
  rw [← advance certificate hx (y/p), join, advance certificate hy]

theorem lifted {a t p m x : Nat} (certificate : a^(t+p) % m = a^t % m)
    (hp : 0 < p) (hx : t ≤ x) :
    a^(x%p+p*t) % m = a^x % m := by
  have lower := Nat.mul_le_mul_right t hp
  rw [Nat.one_mul] at lower
  apply certified certificate (by omega) hx
  simp

def tower (a : Nat) : Nat → Nat
  | 0 => 1
  | h+1 => a ^ tower a h

theorem tall {a : Nat} (ha : 2 ≤ a) (h : Nat) : h < tower a h := by
  induction h with
  | zero => rw [tower]; decide
  | succ h ih =>
    rw [tower]
    have step := Nat.lt_of_lt_of_le (Nat.lt_two_pow_self (n := tower a h))
      (Nat.pow_le_pow_left ha (tower a h))
    omega

/-- A finite chain of checked periods ending at modulus one. -/
inductive Chain (a t : Nat) : Nat → Nat → Prop where
  | endAtOne : Chain a t 1 0
  | step {m p k} : a^(t+p) % m = a^t % m → Chain a t p k → Chain a t m (k+1)

theorem stable {a t m k : Nat} (ha : 2 ≤ a) (chain : Chain a t m k)
    (i j : Nat) (hi : k+t ≤ i) (hj : k+t ≤ j) :
    tower a i % m = tower a j % m := by
  induction chain generalizing i j with
  | endAtOne => rw [Nat.mod_one, Nat.mod_one]
  | @step m p k certificate _ inner =>
    cases i with
    | zero => omega
    | succ i =>
      cases j with
      | zero => omega
      | succ j =>
        rw [tower, tower]
        exact certified certificate (by have := tall ha i; omega) (by have := tall ha j; omega)
          (inner i j (by omega) (by omega))

def arrows : Nat → Nat → Nat
  | 0 => fun n => 3^n
  | r+1 => fun n => Nat.rec 1 (fun _ prior => arrows r prior) n

theorem stepArrow (r n : Nat) : arrows (r+1) (n+1) = arrows r (arrows (r+1) n) := by
  rw [arrows]

theorem more (r n : Nat) : n < arrows r n := by
  induction r generalizing n with
  | zero =>
    rw [arrows]
    exact Nat.lt_of_lt_of_le Nat.lt_two_pow_self (Nat.pow_le_pow_left (by decide : 2 ≤ 3) _)
  | succ r ih =>
    induction n with
    | zero => rw [arrows]; exact Nat.zero_lt_one
    | succ n prev =>
      rw [stepArrow]
      have := ih (arrows (r+1) n)
      omega

theorem one (r : Nat) : arrows r 1 = 3 := by
  induction r with
  | zero => rfl
  | succ r ih => rw [stepArrow r 0]; exact ih

theorem two (r : Nat) : arrows (r+1) 2 = arrows r 3 := by
  rw [stepArrow r 1, one]

theorem towerHeight (r n : Nat) : ∃ h, n ≤ h ∧ arrows (r+1) n = tower 3 h := by
  induction r generalizing n with
  | zero =>
    refine ⟨n, Nat.le_refl _, ?_⟩
    induction n with
    | zero => rfl
    | succ n ih => rw [stepArrow, ih, tower, arrows]
  | succ r ih =>
    cases n with
    | zero => exact ⟨0, Nat.le_refl _, by rw [arrows, tower]; rfl⟩
    | succ n =>
      rw [stepArrow]
      obtain ⟨h, bound, eq⟩ := ih (arrows (r+2) n)
      exact ⟨h, Nat.le_trans (more _ _) bound, eq⟩

theorem large (r : Nat) : 3^27 ≤ arrows (r+1) 3 := by
  induction r with
  | zero => decide
  | succ r ih =>
    rw [stepArrow _ 2, two]
    exact Nat.le_trans ih (Nat.le_of_lt (more _ _))

theorem high (r : Nat) : ∃ h, 3^27 ≤ h ∧ arrows (r+2) 3 = tower 3 h := by
  rw [stepArrow _ 2, two]
  obtain ⟨h, bound, eq⟩ := towerHeight r (arrows (r+1) 3)
  exact ⟨h, Nat.le_trans (large r) bound, eq⟩

-- graham 0 is G1, graham 63 is Graham's number.
def graham : Nat → Nat
  | 0 => arrows 3 3
  | n+1 => arrows (graham n - 1) 3

theorem grahamHeight (n : Nat) : ∃ h, 3^27 ≤ h ∧ graham n = tower 3 h := by
  have bound (k : Nat) : 3 < graham k := by cases k <;> rw [graham] <;> exact more _ _
  cases n with
  | zero => exact high 1
  | succ n =>
    have := bound n
    rw [graham, show graham n - 1 = graham n - 3 + 2 by omega]
    exact high _

theorem grahamGrid {t m k : Nat} (n : Nat) (chain : Chain 3 t m k) (size : k+t ≤ 3^27) :
    graham n % m = tower 3 (3^27) % m := by
  obtain ⟨h, hh, eq⟩ := grahamHeight n
  rw [eq]
  exact stable (by decide) chain _ _ (Nat.le_trans size hh) size

#print axioms lifted
#print axioms stable
#print axioms grahamGrid
end Unbound.TowerReduction
