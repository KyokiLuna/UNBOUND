import Std

namespace Unbound

private theorem splitCell (x w : Int) : x % w + x / w * w = x := by
  rw [Int.emod_def, Int.mul_comm (x / w), Int.sub_add_cancel]

/-- A coordinate (a*x+b)/d uses the phase of x modulo w*d, even when the
    coefficient, offset or coordinate is negative. Keep the fractional
    numerator as well as the block within the cell. -/
theorem affinePhase (x r a b d w : Int) (hd : 0 < d) (_hw : 0 < w)
    (phase : x % (w*d) = r) :
    (a*x+b)/d % w = (a*r+b)/d % w ∧ (a*x+b) % d = (a*r+b) % d := by
  let q := x / (w*d)
  have split : x = r + q * (w*d) := by
    rw [← phase]
    exact (splitCell x (w*d)).symm
  have eq : a*x+b = a*r+b + (a*q*w)*d := by
    calc
      a*x+b = a*(r+q*(w*d))+b := congrArg (fun z => a*z+b) split
      _ = a*r+b + (a*q*w)*d := by
        rw [Int.mul_add, Int.add_right_comm, Int.mul_assoc (a*q) w d, Int.mul_assoc a q]
  have nz : d ≠ 0 := by omega
  rw [eq, Int.add_mul_ediv_right _ _ nz]
  simp

/-- The separately retained player fraction c/e need not enlarge the
    anchor modulus. Both the block and final fractional numerator of
    (a*x+b)/d + c/e are recovered using only x modulo w*d. -/
theorem affineWithResidual (x r a b c d e w : Int) (hd : 0 < d)
    (he : 0 < e) (_hw : 0 < w) (phase : x % (w*d) = r) :
    ((a*x+b)*e+c*d)/(d*e) % w = ((a*r+b)*e+c*d)/(d*e) % w ∧
    ((a*x+b)*e+c*d) % (d*e) = ((a*r+b)*e+c*d) % (d*e) := by
  let q := x / (w*d)
  have split : x = r + q * (w*d) := by
    rw [← phase]
    exact (splitCell x (w*d)).symm
  have term : a*x+b = a*r+b + (a*q*w)*d := by
    calc
      a*x+b = a*(r+q*(w*d))+b := congrArg (fun z => a*z+b) split
      _ = a*r+b + (a*q*w)*d := by
        rw [Int.mul_add, Int.add_right_comm, Int.mul_assoc (a*q) w d, Int.mul_assoc a q]
  have eq : (a*x+b)*e+c*d = (a*r+b)*e+c*d + (a*q*w)*(d*e) := by
    rw [term, Int.add_mul, Int.add_right_comm, Int.mul_assoc (a*q*w) d e]
  have pos : 0 < d*e := Int.mul_pos hd he
  have nz : d*e ≠ 0 := by omega
  rw [eq, Int.add_mul_ediv_right _ _ nz]
  simp

/-- The relative owner after any signed change in numerator can be found
    without evaluating the old absolute owner. -/
theorem ownerCarry (x delta width : Int) (positive : 0 < width) :
    (x+delta)/width - x/width = (x%width + delta)/width := by
  have move : x + delta = x%width + delta + (x/width)*width := by
    rw [Int.add_right_comm, splitCell]
  rw [move, Int.add_mul_ediv_right _ _ (by omega)]
  omega

#print axioms affinePhase
#print axioms affineWithResidual
#print axioms ownerCarry
end Unbound
