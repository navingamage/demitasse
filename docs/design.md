# Design notes

Notes on the decisions that weren't obvious, and what they cost.

## Layers

```
classfile/   bytes  ->  ClassFile        parsing only, no semantics
bytecode/    Code[] ->  Instruction[]    decoding only, no execution
runtime/     ClassFile -> Klass          linking, layout, the object model
interp/      Klass  ->  behaviour        the dispatch loop
natives/     host   ->  guest            the standard library we didn't write
cli/                                     disasm and run
```

Each layer only knows about the one below it. The disassembler and the
interpreter are peers over `bytecode/`, which is why they share a decoder — see
below.

## One decoder, decoded once

Bytecode is variable-length and not self-synchronising: you can only walk it
forwards from pc 0, and getting an instruction length wrong desynchronises
everything after it. That makes instruction length the single fact the
disassembler and the interpreter must agree on absolutely.

So there is one `CodeReader`, and `Method` runs it once at link time into an
array indexed by pc. Two consequences fall out:

- A loop body is decoded once no matter how many times it runs. Re-decoding per
  instruction would make this a parser with delusions rather than an
  interpreter.
- Interior bytes of multi-byte instructions are `null` in that array, so a
  branch into the middle of an instruction is caught rather than executed as an
  opcode.

`wide` is folded into the instruction it modifies instead of being surfaced as
its own instruction, so nothing downstream has to remember that a prefix might
be pending. The `length()` still counts the prefix byte, so pc arithmetic works.

## Frame layout

Locals and the operand stack live in one slot array, the stack starting where
the locals end. Every slot is two parallel entries — a `long` of primitive bits
and an `Object` reference — of which exactly one is meaningful.

The alternatives both allocate on every arithmetic instruction: boxing into
`Object` obviously, and a tagged `Value` record no less so. Parallel arrays keep
`iadd` to two array reads and a write.

The layout also makes the untyped instructions fall out for free. `dup`,
`dup2_x2` and `swap` are defined on *slots*, not on values — they do not know
what they are moving. With parallel arrays that is exactly what they do: copy
both halves and let whichever one was live stay live. The whole `dup` family
collapses into one method taking a count and a depth.

`long` and `double` occupy two slots, the value in the lower one and the upper
one dead. That is why `pop2` exists, and why you cannot `iload` the second half
of a `long`.

## Calls are host recursion

A guest method call is a host method call: the interpreter calls itself. The
payoff is exception handling. A guest `athrow` becomes a host `throw`, which
unwinds guest frames and host frames in step, and the exception table search
becomes an ordinary `catch`. The alternative — threading an explicit result type
through every instruction — buys nothing here except a slower `athrow`.

The cost is that guest stack depth is bounded by host stack depth. So there is
an explicit frame limit that trips first, which turns a host `StackOverflowError`
carrying no useful information into a guest `StackOverflowError` the program can
catch, with a guest stack trace.

That trace is accumulated *during* unwinding, appended frame by frame as the
exception passes through handlers that don't match. By the time anything catches
it, every frame it came through has already been popped — so reading the trace
off the interpreter afterwards would find nothing.

## Argument passing is a slot copy

The caller's operand stack already holds the arguments contiguously, in order,
with wide values taking two slots. That is exactly the layout the callee's
locals want. So passing arguments is one `arraycopy` per half and never consults
the descriptor. Real JVMs go further and overlap the two frames so the copy
disappears entirely.

## No verifier

A real JVM proves, before execution, that every instruction finds the types it
expects on the stack. This does not. The checks that remain are the ones with
observable semantics — null dereference, array bounds, division by zero — plus
enough structural checking in `Frame` that malformed input fails as a
diagnosable error rather than as garbage.

This is a real gap, not an oversight. Verification is a dataflow analysis over
the `StackMapTable` and is a project in its own right; the interpreter is
written so that its absence produces `VmError` with a frame and a pc, not
silent corruption.

## Built-ins instead of a JDK

`java/lang/String` here has no `value` array and no `coder` — it is a class with
a host `String` in its payload, and the methods on it are host code. Same for
`StringBuilder`, `System.out`, and a small but real exception hierarchy.

The limitation is honest: a program that reflects over `String`'s fields finds
none. The trade buys the ability to run a program with nothing on the class path
but the program, which is what makes the examples runnable and the tests fast.
The class path always wins — point it at a real `java.base` and these are never
consulted.

`Object.<init>` matters more than it looks. Every constructor javac emits ends
in a chain of `invokespecial` up to it, so without that one no-op native,
nothing can be constructed at all.

## invokedynamic

Only one bootstrap is implemented: `StringConcatFactory`.

Since Java 9, `"a" + b` is not a `StringBuilder` chain in the bytecode — it is a
single `invokedynamic`. Implementing that instruction properly means
implementing method handles, which means most of `java.lang.invoke`.
Recognising this one bootstrap and splicing its recipe directly is about a
hundred lines and makes almost every ordinary program runnable.

Everything else — lambdas, records' generated `equals`, pattern matching —
fails loudly and names the bootstrap it was asked for. Producing a plausible
wrong answer is the one outcome a VM must never have.

## How it's tested

Three layers, in increasing order of how much they prove:

1. **Unit tests** on hand-assembled bytecode, for the cases with no compiler
   that would emit them: `wide iinc`, switch alignment padding, unsorted
   `lookupswitch` pairs, a branch into an operand byte.

2. **Differential against `javap`** — every class this build produces is
   disassembled by both, and the instruction streams must match. This covers
   compiler output no hand-written fixture would think to include, and `javap`
   has been right for thirty years.

3. **Differential against a real JVM** — every program in `examples/` is run on
   `java` and on this, and the output must be byte-identical. A recorded golden
   file would only record what this VM did last time, which is the thing under
   test.

End-to-end fixtures are Java source compiled by the JDK's own `javac` at test
time, not checked-in `.class` files. Binaries in a repository are unreviewable:
you cannot see in a diff what the test actually exercises.

## Known gaps

- No verifier (above).
- No threads, and therefore no memory model. `monitorenter` is a null check.
  Half a memory model is worse than none.
- `invokedynamic` beyond string concatenation, so no lambdas.
- `jsr`/`ret`, removed from the format in Java 7, are rejected rather than
  implemented.
- No garbage collector: guest objects are host objects, so the host collector
  does the work. This is a feature at this size and a wall beyond it.
