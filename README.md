# demitasse

A small JVM, written in Java. It reads `.class` files, disassembles them, and
runs the bytecode.

```console
$ demitasse run -cp examples Brainfuck
Hello World!
```

That is a Brainfuck interpreter — a fetch-decode-execute loop over a tape and a
program counter — running on a fetch-decode-execute loop over an operand stack
and a program counter. Turtles, briefly.

## What it does

- **Reads class files.** The whole structure of JVMS chapter 4: constant pool,
  fields, methods, attributes, `Code`, exception tables, `BootstrapMethods`.
  Attributes it doesn't interpret keep their bytes rather than being dropped.
- **Disassembles**, in roughly the shape `javap -c` does — and is tested against
  `javap` on every class in its own build.
- **Interprets.** The full instruction set bar `jsr`/`ret`: arithmetic in all
  four numeric types, both switches, arrays including multi-dimensional,
  virtual and interface dispatch, static initialisers, exceptions with real
  handler matching, and `invokedynamic` for string concatenation.
- **Needs no JDK on the class path.** `java/lang/Object`, `String`,
  `StringBuilder`, `System.out` and a working exception hierarchy are built in.
  A real `java.base` on the class path takes precedence over all of them.

About 5,600 lines of main source and no dependencies outside JUnit.

## Try it

```bash
mvn package
```

```bash
java -jar target/demitasse.jar run -cp examples Mandelbrot
```

```
.........::::::--------------------=======+++*@=@.-*======-----:::::::::
........:::::-------------------========++++#%@-..%*++=====------:::::::
.......::::------------------=========+++**%=  @@+=.#++++====------:::::
......:::------------------========++****##% @@@@@: %#**++++==-------:::
......::-----------------======+++*%:*=@@*# +%@@@%*==-@%##%-*+=-------::
.....:----------------====++++++**#%. @@ @@@@@@@@@@@@@@--@*+ *+=-------:
....::-------------==+++++++++***#@=:%@@@@@@@@@@@@@@@@@@@@-:#*+==-------
```

Or look at what it is executing:

```bash
java -jar target/demitasse.jar disasm -p target/examples/Mandelbrot.class
```

```
  public static void main(java.lang.String[]);
    descriptor: ([Ljava/lang/String;)V
    stack=6, locals=19, args_size=1
    Code:
         0: aload_0
         1: arraylength
         2: ifle            14
         5: aload_0
         6: iconst_0
         7: aaload
         8: invokestatic    #7 // java.lang.Integer.parseInt:(Ljava/lang/String;)I
```

## Commands

```
demitasse disasm [-p] <file.class>...         disassemble, like javap -c
    -p    also dump the constant pool

demitasse run [-cp <path>] <class> [args...]  interpret a program
    -cp   class path: directories and jars (defaults to '.')
```

## How it's tested

199 tests, in three layers of increasing strength:

- **Unit tests** on hand-assembled bytecode, for cases no compiler would emit:
  `wide iinc`, switch alignment padding, unsorted `lookupswitch` pairs, a branch
  landing inside an operand byte.
- **Differential against `javap`** — every class this build produces is
  disassembled by both, and the instruction streams must match. That covers
  compiler output no hand-written fixture would include.
- **Differential against a real JVM** — every program in `examples/` runs on
  `java` and on this, and the output must be byte-identical. Mandelbrot turns
  any floating point error into a visibly wrong character; the sieve depends on
  byte array narrowing; Life is built on arrays of arrays.

End-to-end fixtures are Java source compiled by the JDK's own `javac` at test
time, not checked-in `.class` files — a binary in a repository is a test you
cannot read in a diff.

## What it does not do

No verifier, no threads, no garbage collector of its own, and no
`invokedynamic` beyond string concatenation — so no lambdas. Each of those is a
deliberate line, and [docs/design.md](docs/design.md) says what each one costs.

## Design notes

[docs/design.md](docs/design.md) — why frames are parallel primitive/reference
arrays, why the disassembler and the interpreter share one decoder, why guest
calls are host recursion, and where that stops working.

## Licence

MIT.
