/* Minimal x86_64 Android executable linked directly against libnode.so,
 * main returns immediately without calling node::Start. Isolates exe
 * load/relocation failures from node::Start runtime failures. */
int main(void) { return 0; }
