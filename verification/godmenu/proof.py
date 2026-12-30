"""Run with Python and z3-solver. Symbolic transition proof, not a JVM verifier."""
from z3 import *

# One arbitrary item type (including metadata), any nonnegative initial count.
P, C, W, S, N = Ints("inventory cursor world spent initial")
G = IntVector("grid", 9)
L = [P, C, W, S] + G
closed = Bool("closed")
def inv(v, end):
    return And(*[x >= 0 for x in v], Sum(v) == N, Implies(end, Sum(v[4:]) == 0))

def prove(label, claim):
    q = Solver()
    q.add(Not(claim))
    result = q.check()
    if result != unsat:
        raise AssertionError((label, result, q.model()))
    print("UNSAT", label)

def step(label, guard, after, end=closed):
    prove(label, Implies(And(inv(L, closed), guard),
                         And(inv(after, end), after[3] >= S)))

prove("base", Implies(N >= 0, inv([N] + [0]*12, False)))
step("cancel, preview, nested confirm, stale callback", True, L)
# Arbitrary conservative transfers, including multi-slot drag and collection.
# A swap is checked independently for each item type.
D = IntVector("delta", 13)
next_slots = [x + dx for x, dx in zip(L, D)]
step("vanilla transfers", And(Not(closed), Sum(D) == 0, D[3] == 0,
                              *[x >= 0 for x in next_slots]), next_slots)
g = Sum(G)
debit = [P,C,W,S+g] + [0]*9
step("successful confirm", Not(closed), debit)
r = Int("returned")
refund = [P+r,C,W+g-r,S] + [0]*9
step("close incl. death, disconnect, reload, overflow", And(r >= 0, r <= g), refund, True)
step("cursor handled by Paper", True, [P+C,0,W,S]+G)
prove("no second debit/refund before new deposit", And(Sum(debit[4:]) == 0, Sum(refund[4:]) == 0))
prove("no second debit after close", Implies(inv(L, closed), Implies(closed, g == 0)))
# A single tagged unit has exactly one location, including the spent sink.
prove("unique ownership", Implies(And(inv(L, closed), N == 1),
                                  Sum([If(x == 1, 1, 0) for x in L]) == 1))
# Close while checking revokes the outstanding commit even if the snapshot matched.
checking, same, active = Bools("checking same active")
can_commit = And(checking, same, active, Not(closed))
prove("stale prepare rejected", Implies(Or(closed, Not(same), Not(active)), Not(can_commit)))

def witness(label, constraints):
    q = Solver()
    q.add(*constraints)
    if q.check() != sat:
        raise AssertionError(label)
    print("SAT", label, q.model())

# Countermodels outside the in-memory contract. Player and world may persist
# different checkpoints. No actual player data or world files are touched.
oldP,newP,oldW,newW = Ints("oldP newP oldW newW")
history = [oldP == 1, oldW == 0, newP == 0, newW == 1, oldP+oldW == newP+newW]
witness("mixed durable snapshots: duplicate", history + [oldP+newW > 1])
witness("mixed durable snapshots: loss", history + [newP+oldW < 1])
witness("crash with unsaved grid", [P==0, W==0, S==0, C==0, N==1, inv(L,closed), P+W+S<N])
witness("external restore after debit", [N==1, inv(L,closed), g==1, Sum(debit)+g>N])

# Control-flow induction for one tagged unit through AltarGrid.consume/close.
# The terminal states track the unit even if a subsequent batch is deposited.
OPEN, CHECKING, COMMITTING, CLOSED = range(4)
phase, in_grid, debited, refunded, paid = Ints("phase in_grid debited refunded paid")
def control(h, i, d, r, p):
    return And(h >= OPEN, h <= CLOSED, i >= 0, d >= 0, r >= 0, p >= 0,
               i+d+r == 1, p <= d, Implies(h == CLOSED, i == 0),
               Implies(h == COMMITTING, i == 0))
valid = control(phase, in_grid, debited, refunded, paid)
prove("control base", control(OPEN, 1, 0, 0, 0))
def transition(name, guard, h, i=in_grid, d=debited, r=refunded, p=paid):
    prove(name, Implies(And(valid, guard), control(h, i, d, r, p)))
transition("prepare", phase == OPEN, CHECKING)
transition("abort", phase == CHECKING, OPEN)
transition("close from any phase", True, CLOSED, 0, debited, refunded + in_grid)
transition("consume and enter commit callback", And(phase == CHECKING, same, active),
           COMMITTING, 0, debited+in_grid, refunded, paid+in_grid)
transition("finish callback", phase == COMMITTING, OPEN)
transition("finally after nested close", phase == CLOSED, CLOSED)
prove("never both paid and refunded", Implies(valid, And(paid <= 1, refunded <= 1, paid+refunded <= 1)))
