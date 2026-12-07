"""Build the diagnostic tracer with the installed Kotlin/Native LLVM (no NDK download)."""
import argparse
import subprocess
from pathlib import Path


def main():
    ap=argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--llvm",type=Path,default=Path.home()/".konan/dependencies/llvm-21-aarch64-macos-essentials-97/bin")
    args=ap.parse_args()
    root=Path(__file__).resolve().parents[1]
    generated=root/"build/native-trace";generated.mkdir(parents=True,exist_ok=True)
    for name in ['libc.so', 'libdl.so']:
        if not (generated/'android-libs'/name).exists():
            ap.error('Missing emulator linker input '+name+'; follow README.md native tracing setup (no NDK required).')
    asm=["sub sp,sp,#0x320"]
    for i in range(0,30,2):asm.append(f"stp x{i},x{i+1},[sp,#{i*8}]")
    asm.append("str x30,[sp,#0xf0]")
    for i in range(0,32,2):asm.append(f"stp q{i},q{i+1},[sp,#{0x100+i*16}]")
    asm += ["mrs x9,fpcr","str x9,[sp,#0x300]","mrs x9,fpsr","str x9,[sp,#0x308]","mov x0,sp","bl trace_capture","ldr x9,[sp,#0x300]","msr fpcr,x9","ldr x9,[sp,#0x308]","msr fpsr,x9"]
    for i in range(0,32,2):asm.append(f"ldp q{i},q{i+1},[sp,#{0x100+i*16}]")
    for i in range(0,30,2):asm.append(f"ldp x{i},x{i+1},[sp,#{i*8}]")
    asm += ["ldr x30,[sp,#0xf0]","add sp,sp,#0x320"]
    def function(name, lines):
        body='\n'.join('    "'+line+'\\n"' for line in lines)
        return '__attribute__((naked,noinline,visibility("hidden"))) void '+name+'(void) { __asm__ volatile(\n'+body+'\n); }\n'
    entry = function('trace_entry', asm+["adrp x16,g_trampoline","ldr x16,[x16,:lo12:g_trampoline]","br x16"])
    leave = function('trace_exit', [line.replace('bl trace_capture','bl trace_after') for line in asm]+['ret'])
    (generated/"native_trace_entry.inc").write_text(entry+leave)
    out=root/"build/generated/nativeTrace/arm64-v8a/libocrtrace.so";out.parent.mkdir(parents=True,exist_ok=True)
    subprocess.run([str(args.llvm/"clang"),"--target=aarch64-linux-android26","-fPIC","-shared","-nostdlib","-fno-builtin","-fno-stack-protector","-mno-outline-atomics","-fvisibility=hidden","-O2","-fuse-ld=lld","-Wl,--no-undefined","-Wl,-z,max-page-size=16384","-Wl,-soname,libocrtrace.so","-I",str(generated),str(root/"tools/native_trace.c"),str(generated/"android-libs/libc.so"),str(generated/"android-libs/libdl.so"),"-o",str(out)],check=True)
    print(out)


if __name__=="__main__":main()
