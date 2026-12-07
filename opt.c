int main( void )
{
    int x;
    x = 0;
    if ( 1 )
        x = 5;
    else
        x = 9;
    if ( 0 )
        x = 7;
    while ( 0 )
        x = x + 1;
    printf( "%d\n", x );
}