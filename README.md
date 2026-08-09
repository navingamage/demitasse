# demitasse

A small JVM, written in Java.

`demitasse` reads `.class` files the way the JVM does — constant pool, attributes,
`Code` — prints them back out like `javap`, and then actually *runs* the bytecode
on an interpreter with its own frames, operand stacks and heap.

Work in progress. See [docs/design.md](docs/design.md) for the layout.

## Build

```
mvn verify
```

## Licence

MIT.
