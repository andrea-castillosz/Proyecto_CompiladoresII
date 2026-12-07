# Compilador Micro-C

Compilador de **µ-C (Micro-C)

## Características

- Análisis léxico y sintáctico con ANTLR 4 (`src/main/antlr4/microc/MicroC.g4`).
- Análisis semántico: declaración antes de uso, redeclaración, `main` sin parámetros, tipos, `break`/`continue` en ciclos, `return`, argumentos y rango de 16 bits.
- Optimización: plegado de constantes (`--sin-plegar` la desactiva).
- Generación de LLVM IR: `if`/`else`, `while`, `repeat-until`, funciones, `printf` y `scanf`.
- Interfaz web con editor, entrada estándar, salida, LLVM IR y árbol de análisis.

## Decisiones

- `int` y `char` son de 16 bits; `main` devuelve `i32`.
- Se reporta solo el primer error.
- Comentarios con `/* ... */`.

## Requisitos

- JDK 21, Maven y LLVM (`winget install LLVM.LLVM`).

## Compilar y usar

En IntelliJ: **Reload Maven** y **Build Project**.

```powershell
java -cp "target\classes;C:\Users\TU_USUARIO\.m2\repository\org\antlr\antlr4-runtime\4.13.2\antlr4-runtime-4.13.2.jar" microc.Main pruebas\ok.c
clang pruebas\ok.ll -o pruebas\ok.exe -Xlinker /defaultlib:legacy_stdio_definitions.lib
.\pruebas\ok.exe
```

## Interfaz web

Corre `microc.ServidorWeb` y abre `http://localhost:8081`.

