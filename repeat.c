int main(void) {
    int i, n;
    i = 0;
    n = 0;

    repeat
        i = i + 1;
        n = n + 10;
    until (i >= 3);
    printf("%d\n", i);     /* esperado: 3 */
    printf("%d\n", n);     /* esperado: 30 */

    n = 0;
    repeat
        n = n + 1;
    until (1);             /* la condicion ya es verdadera: se ejecuta una vez */
    printf("%d\n", n);     /* esperado: 1 */

    i = 0;
    repeat
        i = i + 1;
        if (i == 2) continue;   /* salta a la condicion */
        if (i == 4) break;      /* sale del ciclo */
    until (i > 10);
    printf("%d\n", i);     /* esperado: 4 */

    return 0;
}