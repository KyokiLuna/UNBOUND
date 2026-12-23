import Std

/- Independent arithmetic for the candidate tower family. No theorem here
   assumes that a tree game has this length, or that an address is a tower. -/
namespace Unbound.ConditionalGrid

def tower : Nat → Nat
  | 0 => 2
  | n + 1 => 2 ^ tower n

theorem growth (n : Nat) : tower n < tower (n + 1) := by
  rw [tower]
  exact Nat.lt_two_pow_self

theorem large (n : Nat) : 18 ≤ tower (n + 3) := by
  induction n with
  | zero => decide
  | succ n ih =>
    have step := growth (n + 3)
    rw [show n.succ + 3 = n + 3 + 1 by omega]
    omega

theorem even (n : Nat) : ∃ t, tower n = 2 * t := by
  cases n with
  | zero => exact ⟨1, rfl⟩
  | succ n =>
    have pos : 0 < tower n := by
      cases n with
      | zero => decide
      | succ m => exact Nat.lt_of_le_of_lt (Nat.zero_le _) (growth m)
    obtain ⟨k, hk⟩ := Nat.exists_eq_succ_of_ne_zero (Nat.ne_of_gt pos)
    exact ⟨2 ^ k, by rw [tower, hk, Nat.pow_succ']⟩

-- 3 * 2^20 covers horizontal sectors, vertical pages and their eightfold lifts.
theorem stable (k : Nat) : 2 ^ (20 + 2 * k) % 3145728 = 1048576 := by
  induction k with
  | zero => decide
  | succ k ih =>
    rw [show 20 + 2 * (k + 1) = (20 + 2 * k) + 2 by omega,
        Nat.pow_add, Nat.mul_mod, ih]

theorem candidate (i : Nat) (hi : 4 ≤ i) :
    (4 * tower i - 1) % 3145728 = 1048575 := by
  obtain ⟨m, hm⟩ : ∃ m, i = m + 3 + 1 := ⟨i - 4, by omega⟩
  rw [hm, tower]
  have size := large m
  obtain ⟨t, ht⟩ := even (m + 3)
  obtain ⟨k, hk⟩ : ∃ k, 2 + tower (m + 3) = 20 + 2 * k := ⟨t - 9, by omega⟩
  rw [show 4 * 2 ^ tower (m + 3) = 2 ^ (20 + 2 * k) by
    rw [← hk, Nat.pow_add]]
  have r := stable k
  have quot := Int.ediv_nonneg (Int.ofNat_le.mpr (Nat.zero_le (2 ^ (20 + 2 * k)))) (show (0 : Int) ≤ 3145728 by decide)
  omega

def aligned (x : Int) : Prop :=
    x % 8 = 7 ∧ x % 16 = 15 ∧ x % 192 = 63 ∧ x % 256 = 255 ∧ x % 512 = 511 ∧ x % 1536 = 1023 ∧
    x % 2048 = 2047 ∧ x % 131072 = 131071 ∧ x % 12288 = 4095 ∧ x % 1048576 = 1048575 ∧
    (-x) % 8 = 1 ∧ (-x) % 16 = 1 ∧ (-x) % 192 = 129 ∧ (-x) % 256 = 1 ∧ (-x) % 512 = 1 ∧ (-x) % 1536 = 513 ∧
    (-x) % 2048 = 1 ∧ (-x) % 131072 = 1 ∧ (-x) % 12288 = 8193 ∧ (-x) % 1048576 = 1

theorem signedGrids (x : Int) (hx : x % 3145728 = 1048575) : aligned x := by
  unfold aligned
  omega

theorem towerAlignment (i : Nat) (hi : 4 ≤ i) : aligned ((4 * tower i - 1 : Nat) : Int) := by
  apply signedGrids
  exact congrArg (fun n : Nat => (n : Int)) (candidate i hi)

#print axioms candidate
#print axioms towerAlignment
end Unbound.ConditionalGrid
