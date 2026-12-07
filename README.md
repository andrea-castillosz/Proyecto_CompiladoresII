# Compilador Micro-C

## Requisitos
- JDK 21
- LLVM 15 o superior (clang), con la librería de C de Windows

## Compilar
En IntelliJ: Build → Build Project (Ctrl + F9).

## Ejecutar el compilador
Desde la raíz del proyecto:

    java -cp target\classes;C:\Users\Valeria Romero\.m2\repository\org\antlr\antlr4-runtime\4.13.2\antlr4-runtime-4.13.2.jar microc.Main pruebas\ok.c

Si el análisis es correcto imprime `Exitoso` y genera `pruebas\ok.ll`.
Si hay error, imprime el tipo (LEXICO, SINTACTICO o SEMANTICO) con línea y columna, y no genera archivo.

## Ejecutar el programa generado
    "C:\Program Files\LLVM\bin\clang.exe" pruebas\ok.ll -o pruebas\ok.exe -Xlinker /defaultlib:legacy_stdio_definitions.lib
    pruebas\ok.exe

## Decisiones de diseño
- `int` y `char` se representan como `i32` en LLVM. [Pendiente: confirmar si deben ser de 16 bits.]
- Las variables se guardan en memoria (`alloca`), y los parámetros se pasan por valor.
- Optimizaciones: plegado de constantes (`PlegadoConstantes`). [Agregar la segunda.]
- Los errores se detienen en el primero.