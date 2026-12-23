#!/usr/bin/env python3
"""T001 build executor: runs the explicit ninja command list without ninja's
job server / shell quoting layer.  Commands are consumed in ninja's topological
order.  Consecutive compilations run in parallel; archive, link and generator
barriers run in order and are checked before the next group starts."""
import argparse, concurrent.futures, hashlib, json, os, re, shutil, subprocess, sys, threading, time

ROOT_ENV = {
    'MINGW': r'C:\LOCAL\DSHA\.build\mingw64\bin',
    'GITBIN': r'C:\Program Files\Git\usr\bin',
    'NDK': r'C:\Android\ndk\android-ndk-r30\toolchains\llvm\prebuilt\windows-x86_64\bin',
    'API': '26',
    'ABI': 'arm64-v8a',
    'TRIPLE': 'aarch64-linux-android',
}

TARGETS = {
    'arm64-v8a': {'triple': 'aarch64-linux-android', 'cpu': 'arm64'},
    'x86_64': {'triple': 'x86_64-linux-android', 'cpu': 'x64'},
}

def make_env():
    env = os.environ.copy()
    env['PATH'] = ROOT_ENV['MINGW'] + ';' + ROOT_ENV['GITBIN'] + ';' + ROOT_ENV['NDK'] + ';' + env.get('PATH','')
    env['SHIM_CLANG_REAL'] = ROOT_ENV['NDK'] + r'\clang.exe'
    env['SHIM_CLANGXX_REAL'] = ROOT_ENV['NDK'] + r'\clang++.exe'
    return env

def split_args(s):
    """gyp emits POSIX single quotes around -D values, but Windows paths in
    the same command are unquoted backslashes.  Strip only quote delimiters;
    preserve all backslashes."""
    toks=[]; cur=[]; ins=False; ind=False
    for c in s:
        if c=="'" and not ind: ins = not ins
        elif c=='"' and not ins: ind = not ind
        elif c.isspace() and not ins and not ind:
            if cur: toks.append(''.join(cur)); cur=[]
        else: cur.append(c)
    if ins or ind: raise ValueError('unbalanced quote')
    if cur: toks.append(''.join(cur))
    return toks

def collapse(s):
    return s.replace('\\\\', '\\')

def tool_exe(p):
    p=collapse(p)
    bare=p.lower().replace('/','\\')
    for name in ('c++.exe','g++.exe','gcc.exe','cc.exe'):
        if os.path.basename(bare)==name and 'mingw' in bare:
            return os.path.join(ROOT_ENV['MINGW'],name)
    return p

def target_clang(argv):
    """Invoke the NDK compiler directly with --target.

    The historical native shim rebuilt a command line by wrapping argv in
    quotes without escaping embedded quotes, corrupting string macros. Calling
    clang++.exe directly lets Python/Windows pass the parsed argv losslessly.
    Accept both target wrappers emitted by gyp for the two supported ABIs.
    """
    base=os.path.basename(argv[0]).lower()
    m=re.match(r'^(aarch64|x86_64)-linux-android(\d+)-clang(\+\+)?(\.exe)?$',base)
    if m:
        real=os.path.join(ROOT_ENV['NDK'],'clang++.exe' if 'clang++' in base else 'clang.exe')
        return [real,'--target=%s-linux-android%s' % (m.group(1),m.group(2))]+argv[1:]
    return argv

def kind(l):
    s=l.lstrip()
    if 'sh -c "' in s: return 'sh-link'
    if s.startswith('cmd /c '):
        if 'rcsT' in s or 'rcs ' in s: return 'cmd-ar'
        if re.search(r'(^|[ &])cp ', s): return 'cmd-copy'
        if 'python' in s.lower(): return 'cmd-python'
        return 'cmd-other'
    if s.startswith('touch '): return 'touch'
    if '-MMD -MF' in s and ' -c ' in s:
        return 'host-compile' if 'mingw' in s.lower() else 'target-compile'
    if s.startswith('C:'):
        return 'host-link' if 'mingw' in s.lower() else 'target-link'
    return 'other'

class Build:
    def __init__(self, cmds, root, jobs, logpath, faildir, skip_existing=True,
                 incremental=False):
        self.cmds=cmds; self.root=root; self.jobs=jobs; self.logpath=logpath; self.faildir=faildir
        self.env=make_env(); self.start=time.time(); self.lock=threading.Lock()
        self.counts={'ran':0,'skipped':0,'rebuilt_quoted':0,'failed':0}
        self.logf=open(logpath,'w',encoding='utf-8',buffering=1,newline='\n')
        os.makedirs(faildir,exist_ok=True)
        self.skip_existing=skip_existing
        self.incremental=incremental
        if incremental:
            self.log('INCREMENTAL mode ON: compile tasks are re-evaluated by '
                     'source mtime vs object mtime (dep-file aware); non-compile '
                     'stages (ar/link/gen/touch) still run every invocation')
        # Objects produced by the old driver lost embedded quotes in a handful
        # of string macros. Rebuild those once; keep a timestamp so a restart
        # does not repeat the whole forced rebuild.
        marker=os.path.join(os.path.dirname(os.path.abspath(logpath)),'t001_quote_fix.epoch')
        if not os.path.exists(marker):
            open(marker,'w').write('objects rebuilt at/after this mtime used the safe executor\n')
        self.force_cutoff=os.path.getmtime(marker)
        host_marker=os.path.join(os.path.dirname(os.path.abspath(logpath)),'t001_host_v8_fix.epoch')
        if not os.path.exists(host_marker):
            open(host_marker,'w').write('host V8 objects rebuilt at/after this mtime use x64 defines\n')
        self.host_v8_cutoff=os.path.getmtime(host_marker)
    def log(self,msg):
        with self.lock:
            self.logf.write('[%+7.1fs] %s\n' % (time.time()-self.start,msg))
    def out(self,msg):
        print('[%+7.1fs] %s' % (time.time()-self.start,msg),flush=True)
    def full(self,p):
        p=collapse(p.strip('"'))
        return p if os.path.isabs(p) else os.path.join(self.root,p)
    def run_proc(self,argv,cwd=None,input_bytes=None,timeout=None):
        try:
            cp=subprocess.run(argv,cwd=cwd or self.root,env=self.env,input=input_bytes,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=timeout)
            out=cp.stdout.decode('utf-8',errors='replace')
            return cp.returncode,out
        except subprocess.TimeoutExpired as e:
            return -999,'TIMEOUT after %ss\n%s'%(timeout,(e.stdout or b'').decode('utf-8',errors='replace'))
        except Exception as e:
            return -998,'EXEC ERROR %r'%(e,)
    def save_fail(self,idx,label,out):
        p=os.path.join(self.faildir,'fail-%05d.txt'%idx)
        open(p,'w',encoding='utf-8',newline='\n').write(label+'\n'+out)
        return p

    def compile_cmd(self,idx,l):
        k=kind(l); argv=split_args(l)
        if k=='host-compile':
            extra=['-DUNICODE','-D_UNICODE','-D_WIN32_WINNT=0x0A00','-DWINVER=0x0A00']
            # Node 24's vendored libuv (Windows host tools) is not yet clean
            # under GCC 15's stricter C defaults; these are diagnostic-only.
            if os.path.basename(argv[0]).lower() in ('gcc.exe','cc.exe'):
                extra+=['-Wno-incompatible-pointer-types','-Wno-discarded-qualifiers']
            # Keep V8's target-arch defines for host tools too: mksnapshot and
            # Torque are x64 PE binaries running V8's arm64 simulator.  The
            # source list is the arm64 one, so changing only the defines to
            # X64 mixes arm64 .cc files with x64 assembler headers.
            argv=[tool_exe(argv[0])]+extra+argv[1:]
        else:
            argv=[tool_exe(argv[0])]+[t for t in argv[1:]]
            if k!='host-compile': argv=target_clang(argv)
        # paths in options may contain doubled separators; never touch -D macro values
        out=None; dep=None
        for i,t in enumerate(argv):
            if t=='-o': out=collapse(argv[i+1])
            if t=='-MF': dep=collapse(argv[i+1])
        if out is None: raise ValueError('compile without -o')
        return k,argv,out,dep

    def _resolve(self,p,bases):
        """Resolve a path that may be absolute, root-relative or relative to one
        of the candidate base directories (out dir / depfile dir)."""
        if os.path.isabs(p): return os.path.normpath(p)
        for b in bases:
            q=os.path.normpath(os.path.join(b,p))
            if os.path.exists(q): return q
        return os.path.normpath(os.path.join(self.root,p))

    def _sources_of(self,argv,dep):
        """Source list for a compile task: explicit source arguments plus the
        -MMD dependency file when it exists. Returns [] when no source can be
        identified (the caller then keeps the conservative full-rebuild path)."""
        srcs=[]
        for t in argv[1:]:
            if t.startswith('-'): continue
            if os.path.splitext(t)[1].lower() in ('.cc','.cpp','.c','.cxx','.S','.s','.asm'):
                srcs.append(t)
        if dep:
            dp=os.path.join(self.root,dep)
            if os.path.exists(dp):
                try:
                    with open(dp,encoding='utf-8',errors='replace') as f:
                        # gcc dep files escape newlines with a trailing backslash
                        buf=[]
                        for line in f:
                            line=line.rstrip('\n\r')
                            if line.endswith('\\'):
                                buf.append(line[:-1]); continue
                            buf.append(line)
                            joined=' '.join(buf); buf=[]
                            for tok in joined.split():
                                if tok and not tok.startswith('#'):
                                    srcs.append(tok)
                except OSError:
                    pass
        return srcs

    def _sources_newer_than_obj(self,outp,dep,argv):
        """True when any source (or header) is newer than the object file.
        Conservative: a missing dep file or unreadable source list means
        'cannot prove staleness' -> treat as stale and recompile."""
        try:
            obj_mtime=os.path.getmtime(outp)
        except OSError:
            return True
        bases=[self.root]
        if dep:
            bases.append(os.path.dirname(os.path.join(self.root,dep)))
        srcs=self._sources_of(argv,dep)
        if not srcs:
            return True
        for s in srcs:
            p=self._resolve(s,bases)
            try:
                if os.path.getmtime(p)>obj_mtime:
                    return True
            except OSError:
                continue
        return False

    def compile_task(self,idx,l,out,dep,argv,force):
        outp=os.path.join(self.root,out)
        if out.lower().startswith('obj.host\\deps\\uv\\src\\unix\\'):
            # gyp leaked libuv's Linux source list into the Windows host toolset.
            # These files cannot compile for PE and are not used by win/ sources.
            return idx,None,0.0,'skipped'
        is_host=os.path.normcase(os.path.dirname(os.path.abspath(argv[0])))==os.path.normcase(os.path.abspath(ROOT_ENV['MINGW']))
        valid=False
        if os.path.exists(outp):
            with open(outp,'rb') as f: magic=f.read(4)
            valid=(magic[:2]==b'\x64\x86') if is_host else (magic==b'\x7fELF')
            if not valid:
                # Cross-contaminated leftovers from earlier failed routes.
                force=True
        if force and valid and os.path.getmtime(outp)>=self.force_cutoff:
            force=False
        if is_host and valid and '-DV8_TARGET_ARCH_ARM64' in l and os.path.getmtime(outp)<self.host_v8_cutoff:
            force=True
        stale=False
        if self.incremental and not force and os.path.exists(outp) and os.path.getsize(outp)>0:
            # t61: real mtime incremental mode. The default path (incremental off)
            # keeps the historical state-based no-op re-run untouched.
            stale=self._sources_newer_than_obj(outp,dep,argv)
            if stale:
                self.log('INCR[%d] %s -> recompiling (source newer than object)'%(idx,os.path.basename(outp)))
        if os.path.exists(outp) and os.path.getsize(outp)>0 and not force and not stale:
            return idx,None,0.0,'skipped'
        for p in (outp,os.path.join(self.root,dep) if dep else None):
            if p: os.makedirs(os.path.dirname(p),exist_ok=True)
        # A stale object must never survive a failed overwrite.
        try:
            if os.path.exists(outp): os.remove(outp)
        except OSError: pass
        t=time.time(); rc,text=self.run_proc(argv)
        dt=time.time()-t
        if rc!=0 or not os.path.exists(outp) or os.path.getsize(outp)==0:
            return idx,text,dt,'failed rc=%s'%rc
        return idx,None,dt,'ran'

    def stage_compiles(self,items,title):
        # items: (idx,line,force)
        if not items: return True
        self.out('compiling %s: %d object(s), jobs=%d'%(title,len(items),self.jobs))
        self.log('BEGIN compiles %s: %d tasks jobs=%d'%(title,len(items),self.jobs))
        ok=True; done=0; ran=0; skipped=0; t0=time.time()
        with concurrent.futures.ThreadPoolExecutor(max_workers=self.jobs) as ex:
            futmap={}
            for idx,l,force in items:
                k,argv,out,dep=self.compile_cmd(idx,l)
                futmap[ex.submit(self.compile_task,idx,l,out,dep,argv,force)]=(idx,l,k)
            for fut in concurrent.futures.as_completed(futmap):
                idx,l,k=futmap[fut]
                try:
                    i,text,dt,status=fut.result()
                except Exception as e:
                    i,text,dt,status=idx,'executor exception %r'%e,0.0,'failed'
                done+=1
                if status=='ran':
                    ran+=1; self.counts['ran']+=1
                    if "='-D" in l: pass
                elif status=='skipped':
                    skipped+=1; self.counts['skipped']+=1
                else:
                    ok=False; self.counts['failed']+=1
                    label='FAIL compile[%d] status=%s kind=%s\n%s'%(idx,status,k,l)
                    p=self.save_fail(idx,label,text or '(no output)')
                    self.out('FAIL compile[%d] %s -> %s'%(idx,status,p))
                    self.log(label+'\n'+(text or '')[-6000:])
                if done%25==0 or done==len(items):
                    el=time.time()-t0
                    s='  %s %d/%d ran=%d skipped=%d rate=%.1f/s elapsed=%.0fs'%(title,done,len(items),ran,skipped,done/max(el,.001),el)
                    self.out(s); self.log(s)
                    # flush concise progress to main stdout only
        self.log('END compiles %s ok=%s ran=%d skipped=%d elapsed=%.1fs'%(title,ok,ran,skipped,time.time()-t0))
        return ok

    def do_ar(self,idx,l):
        # cmd /c rm -f ARCHIVE && ar rcsT ARCHIVE members...
        m=re.match(r'^cmd /c rm -f (\S+) && ar rcsT\s+(\S+)\s+(.*)$',l.strip())
        if not m: return False,'unrecognized ar line'
        out=collapse(m.group(1)); out2=collapse(m.group(2)); members=[collapse(x) for x in m.group(3).split()]
        members=[x for x in members if not x.lower().startswith('obj.host\\deps\\uv\\src\\unix\\')]
        if out!=out2: return False,'archive mismatch %s %s'%(out,out2)
        missing=[x for x in members if not os.path.exists(os.path.join(self.root,x))]
        if missing:
            return False,'%d archive member(s) missing, e.g. %s'%(len(missing),missing[:8])
        outp=os.path.join(self.root,out); os.makedirs(os.path.dirname(outp),exist_ok=True)
        rsp=os.path.join(self.faildir,'ar-%05d.rsp'%idx)
        with open(rsp,'w',encoding='utf-8',newline='\n') as f:
            # GNU ar's @file parser treats backslash as an escape; MSYS
            # tooling accepts forward slashes for these relative Windows paths.
            for x in members: f.write(x.replace('\\','/')+'\n')
        if os.path.exists(outp): os.remove(outp)
        ar=os.path.join(ROOT_ENV['MINGW'],'ar.exe')
        t=time.time(); rc,text=self.run_proc([ar,'rcs',out,'@'+rsp],timeout=300)
        dt=time.time()-t
        if rc!=0: return False,'rc=%s after %.1fs\n%s'%(rc,dt,text[-8000:])
        if not os.path.exists(outp) or os.path.getsize(outp)<=8:
            return False,'archive missing/empty after ar rc=%s\n%s'%(rc,text[-2000:])
        # verify member table count; ar t can be large, write stdout to file via subprocess directly to avoid pipe limits
        try:
            tp=subprocess.run([ar,'t',out],cwd=self.root,env=self.env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=120)
            names=[x for x in tp.stdout.decode('utf-8',errors='replace').splitlines() if x.strip()]
        except Exception as e:
            return False,'ar t failed %r'%e
        if tp.returncode!=0 or len(names)!=len(members):
            return False,'ar table mismatch: expected %d got %d rc=%s\n%s'%(len(members),len(names),tp.returncode,tp.stdout[-2000:])
        self.log('AR[%d] %s members=%d size=%d elapsed=%.1fs'%(idx,out,len(names),os.path.getsize(outp),dt))
        return True,'members=%d size=%d'%(len(names),os.path.getsize(outp))

    def run_simple(self,idx,argv,expect=None,timeout=None,label=''):
        t=time.time(); rc,text=self.run_proc(argv,timeout=timeout); dt=time.time()-t
        if rc!=0:
            return False,'rc=%s elapsed=%.1fs\n%s'%(rc,dt,text[-12000:])
        if expect:
            p=os.path.join(self.root,collapse(expect))
            candidates=[p]
            if not p.lower().endswith('.exe'): candidates.append(p+'.exe')
            if not any(os.path.exists(q) and os.path.getsize(q)>0 for q in candidates):
                return False,'rc=0 but expected output missing/empty: %s\n%s'%(expect,text[-4000:])
        self.log('OK[%d] %s elapsed=%.1fs%s'%(idx,label or ' '.join(argv[:2]),dt,(' out='+expect) if expect else ''))
        if text.strip(): self.log('OUTPUT[%d]:\n%s'%(idx,text[-6000:]))
        return True,'elapsed=%.1fs'%dt

    def do_touch(self,idx,l):
        p=self.full(l.strip()[len('touch '):].strip())
        os.makedirs(os.path.dirname(p),exist_ok=True)
        if os.path.exists(p): os.utime(p,None)
        else: open(p,'w').close()
        return True,''

    def do_link(self,idx,l,k):
        argv=[collapse(a) for a in split_args(l)]
        argv[0]=tool_exe(argv[0])
        argv=target_clang(argv)
        if k=='host-link':
            # gyp's Linux template leaks -rdynamic into the MinGW host link;
            # PE/COFF has no ELF dynamic-export-table flag.
            argv=[a for a in argv if a not in ('-rdynamic','-Wl,--no-undefined','-ldl','-lrt')]
            # Some host tools (node_js2c) use wmain under UNICODE, while ICU
            # generators use plain main. Pick the matching MinGW entry stub.
            first_obj=next((a for a in argv if a.lower().endswith('.o')),None)
            if first_obj:
                nm=os.path.join(ROOT_ENV['MINGW'],'nm.exe')
                nt=subprocess.run([nm,first_obj],cwd=self.root,env=self.env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT)
                if re.search(r'\b[TW] wmain\b',nt.stdout.decode('utf-8',errors='replace')):
                    argv.insert(1,'-municode')
            # Node/V8 host generators call Win32 services (winmm timeGetTime,
            # dbghelp symbolizer, COM/registry/network APIs). gyp only emits
            # those libraries for MSVC; MinGW needs them after the archives.
            argv.extend(['-lwinmm','-ldbghelp','-lole32','-luuid','-lshlwapi',
                         '-lws2_32','-lpsapi','-liphlpapi','-luserenv','-lbcrypt',
                         '-lcrypt32','-lwinhttp','-ladvapi32','-lshell32','-luser32',
                         '-lkernel32','-loleaut32','-lwsock32'])
        elif k=='target-link':
            # Node's bundled zlib probes ARM features through NDK's
            # cpu-features.c. gyp adds the include path but no library edge.
            argv.insert(argv.index('-Wl,--end-group'),r'obj\deps\zlib\libcpufeatures.a')
        outp=None
        for i,t in enumerate(argv):
            if t=='-o': outp=argv[i+1]
        ok,detail=self.run_simple(idx,argv,expect=outp,timeout=1800,label=('%s ' % k)+argv[0])
        return ok,detail

    def ensure_gen_dirs(self,wd,raw):
        # Several V8/Node generator actions redirect stdout to a nested gen path
        # or open it without creating the parent directory. They then exit 0 but
        # write no file. Create exactly the parents of paths advertised by the
        # command itself.
        for token in re.findall(r'"([^"]+)"|([^\s"]+)',raw):
            p=next(x for x in token if x)
            p=collapse(p.strip('"'))
            if re.search(r'(?:^|[\\/])gen[\\/]',p) and re.search(r'\.(?:h|cc|inc|json|list|stamp)$',p,re.I):
                full=os.path.normpath(p if os.path.isabs(p) else os.path.join(wd,p))
                os.makedirs(os.path.dirname(full),exist_ok=True)

    def do_cmd(self,idx,l,k):
        raw=re.sub(r'^cmd /c\s+','',l.strip())
        raw=collapse(raw)
        wd=self.root
        if raw.startswith('cd ') and ' && ' in raw:
            wd=os.path.normpath(os.path.join(self.root,raw[3:].split(' && ',1)[0].strip()))
        self.ensure_gen_dirs(wd,raw)
        # Torque receives ~800 torque files on one command line (~8.3 KB).
        # That exceeds cmd.exe's 8191-character limit, but not CreateProcess's
        # 32767-character limit. Run generated executables directly from the
        # requested working directory with argv intact.
        if len(raw)>8000 and raw.startswith('cd ') and ' && ' in raw and not re.search(r'[<>|]',raw):
            wd,exe_line=raw[3:].split(' && ',1)
            argv=[collapse(a) for a in split_args(exe_line)]
            wd=os.path.normpath(os.path.join(self.root,wd.strip()))
            cand=os.path.normpath(os.path.join(wd,argv[0]))
            if os.path.exists(cand+'.exe'): argv[0]=cand+'.exe'
            elif os.path.exists(cand): argv[0]=cand
            # V8's torque binary mis-handles a relative -o that mixes '/' and
            # '\\': it opens its output files against the wrong base and, when
            # the parent dir is absent, silently writes nothing yet exits 0.
            # Resolve -o (and any --output) against the action cwd so torque
            # always receives a single, native-separator absolute path.
            exebase=os.path.basename(argv[0]).lower()
            torque_out=None
            if exebase.startswith('torque'):
                for i,a in enumerate(argv):
                    if a in ('-o','--output') and i+1<len(argv):
                        argv[i+1]=os.path.normpath(os.path.join(wd,argv[i+1]))
                        torque_out=argv[i+1]
                if torque_out:
                    os.makedirs(torque_out,exist_ok=True)
                    # Source-specific generated files are written under the output
                    # root using each .tq path (e.g. src/objects/foo-tq.inc). The
                    # upstream writer does not create those subdirectories and
                    # silently loses those outputs when absent.
                    for a in argv[1:]:
                        if a.lower().endswith('.tq'):
                            rel=os.path.dirname(a.replace('/',os.sep))
                            if rel: os.makedirs(os.path.join(torque_out,rel),exist_ok=True)
            t=time.time()
            try:
                cp=subprocess.run(argv,cwd=wd,env=self.env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=1800)
                text=cp.stdout.decode('utf-8',errors='replace'); rc=cp.returncode
            except subprocess.TimeoutExpired:
                return False,'TIMEOUT 1800s'
            except OSError as e:
                return False,'direct exec failed: %r'%(e,)
            dt=time.time()-t
            if rc!=0: return False,'rc=%s elapsed=%.1fs\n%s'%(rc,dt,text[-12000:])
            # Guard against a generator that returns 0 but emits nothing: if the
            # command declared an output directory, require it to be non-empty.
            if exebase.startswith('torque'):
                if not torque_out or not os.path.isdir(torque_out) or not os.listdir(torque_out):
                    return False,'torque rc=0 but produced no output in %s\n%s'%(torque_out,text[-4000:])
            self.log('OK[%d] %s direct elapsed=%.1fs'%(idx,k,dt))
            if text.strip(): self.log('OUTPUT[%d]:\n%s'%(idx,text[-8000:]))
            return True,'elapsed=%.1fs'%dt
        # gyp's command templates mix ..\\..\\out\\Release/foo forward slashes;
        # cmd.exe stops the command token at '/', so use native separators.
        raw=raw.replace('/', '\\')
        # A few upstream generator scripts (notably V8's
        # check_protocol_compatibility.py) write a --stamp file but expect its
        # parent directory to have been created elsewhere.  A cold out tree has
        # no such directory yet.  Create only the parents requested by the
        # generator itself; never pre-create arbitrary output names.
        if k=='cmd-python':
            wd=self.root
            if raw.startswith('cd ') and ' && ' in raw:
                wd=os.path.normpath(os.path.join(self.root,raw[3:].split(' && ',1)[0].strip()))
            def gen_path(rel):
                rel=collapse(rel.strip('"'))
                return os.path.normpath(rel if os.path.isabs(rel) else os.path.join(wd,rel))
            for m in re.finditer(r'--(stamp)\s+("[^"]+"|\S+)',raw):
                os.makedirs(os.path.dirname(gen_path(m.group(2))),exist_ok=True)
            bases=list(re.finditer(r'--(?:output_base|output-dir|output_dir)\s+("[^"]+"|\S+)',raw))
            for m in bases:
                os.makedirs(gen_path(m.group(1)),exist_ok=True)
            # V8's inspector code_generator.py uses one-level os.mkdir for its
            # configured output directories (including paths with .. segments).
            # Create just their normalized parents; the generator makes the
            # leaf directories and files itself.
            if bases and 'code_generator.py' in raw:
                cfg=re.search(r'--config\s+("[^"]+"|\S+)',raw)
                if cfg:
                    data=json.load(open(gen_path(cfg.group(1)),encoding='utf-8'))
                    for section in ('protocol','exported','lib'):
                        value=data.get(section,{})
                        output=value.get('output') if isinstance(value,dict) else None
                        if output:
                            for b in bases:
                                target=os.path.normpath(os.path.join(gen_path(b.group(1)),output))
                                os.makedirs(os.path.dirname(target),exist_ok=True)
            # Node's protocol converter takes its output JSON as a positional
            # argument and opens it without creating the containing directory.
            if 'convert_protocol_to_json.py' in raw:
                conv=re.search(r'convert_protocol_to_json\.py\s+\S+\s+("[^"]+"|\S+)',raw)
                if conv:
                    os.makedirs(os.path.dirname(gen_path(conv.group(1))),exist_ok=True)
        # mksnapshot writes its startup/embedded sources into obj/.../v8_snapshot.gen,
        # a directory Ninja normally creates itself.  Our direct executor must
        # create that output parent before invoking the tool.
        if 'mksnapshot' in raw:
            wd0=self.root
            if raw.startswith('cd ') and ' && ' in raw:
                wd0=os.path.normpath(os.path.join(self.root,raw[3:].split(' && ',1)[0].strip()))
            for flag in ('--startup_src','--embedded_src'):
                m=re.search(re.escape(flag)+r'\s+("[^"]+"|\S+)',raw)
                if m:
                    p=collapse(m.group(1).strip('"'))
                    full=os.path.normpath(p if os.path.isabs(p) else os.path.join(wd0,p))
                    os.makedirs(os.path.dirname(full),exist_ok=True)
        # Use cmd's own built-ins (cd && ..., copy) with Git usr/bin and MinGW on PATH.
        try:
            # Pass cmd's command line verbatim. Python's list2cmdline would
            # backslash-escape embedded quotes, which cmd.exe does not parse
            # as escapes (dropping --config_value arguments).
            t=time.time(); cp=subprocess.run('cmd.exe /d /s /c "'+raw+'"',cwd=self.root,env=self.env,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=1800)
            text=cp.stdout.decode('utf-8',errors='replace'); rc=cp.returncode; dt=time.time()-t
        except subprocess.TimeoutExpired as e:
            return False,'TIMEOUT 1800s'
        if rc!=0: return False,'rc=%s elapsed=%.1fs\n%s'%(rc,dt,text[-12000:])
        self.log('OK[%d] %s elapsed=%.1fs :: %s'%(idx,k,dt,raw[:300]))
        if text.strip(): self.log('OUTPUT[%d]:\n%s'%(idx,text[-8000:]))
        return True,'elapsed=%.1fs'%dt

    def do_shlink(self,idx,l):
        # Run the link directly, then create the linker TOC with NDK llvm tools.
        ndkxx=os.path.join(ROOT_ENV['NDK'],'clang++.exe')
        librel=os.path.join('lib','libnode.so')
        outp=os.path.join(self.root,librel)
        # Ninja materializes rspfile_content only at build time.  The old
        # PowerShell driver (and ninja -t commands) never created this file.
        # Read the solink edge's explicit inputs and emit exactly
        #   -Wl,--whole-archive $in $solibs -Wl,--no-whole-archive $libs
        # ($solibs and $libs are undefined in this generated scope).
        ninjafile=os.path.join(self.root,'obj','libnode.ninja')
        txt=open(ninjafile,encoding='utf-8').read()
        j=txt.index(': solink')
        k=txt.index('\n  ld =',j)
        edge=txt[j+len(': solink'):k].replace('$',' ').strip()
        explicit=edge.split('|',1)[0].split()
        if len(explicit)<10:
            return False,'refusing to write link rsp: only %d explicit inputs parsed'%len(explicit)
        bad=[x for x in explicit if not os.path.exists(os.path.join(self.root,collapse(x)))]
        if bad: return False,'link inputs missing: %s'%bad
        os.makedirs(os.path.join(self.root,'lib'),exist_ok=True)
        rsp=os.path.join(self.root,'lib','libnode.so.rsp')
        # clang treats backslash as an escape character when reading a
        # response file, silently concatenating obj\src\foo.o into
        # objsrcfoo.o.  Forward slashes are accepted by the Windows tool.
        def rsp_path(p):
            return collapse(p).replace('\\','/')
        with open(rsp,'w',encoding='utf-8',newline='\n') as f:
            f.write('-Wl,--whole-archive\n')
            for x in explicit: f.write(rsp_path(x)+'\n')
            f.write('-Wl,--no-whole-archive\n')
            f.write(rsp_path('obj\\deps\\zlib\\libcpufeatures.a')+'\n')
        self.log('RSP written %s: %d explicit inputs'%(rsp,len(explicit)))
        for p in (outp,outp+'.TOC',outp+'.tmp'):
            if os.path.exists(p): os.remove(p)
        os.makedirs(os.path.dirname(outp),exist_ok=True)
        # T001-L link-time fix: the baseline link left __android_log_print out of
        # DT_NEEDED even though libnode.so imports it (R_AARCH64_JUMP_SLOT), so
        # every device-side load needed an external liblogshim.so.  Linking -llog
        # records liblog.so in DT_NEEDED and lets the Android linker resolve it
        # from the system namespace.  LIBNODE_LINK_LOG=0 reproduces the old
        # (shim-required) link for CI comparison; default is the fixed link.
        link_log=os.environ.get('LIBNODE_LINK_LOG','1').strip().lower() not in ('0','false','off','no','')
        argv=[ndkxx,'--target=%s%s' % (ROOT_ENV['TRIPLE'],ROOT_ENV['API']),'-shared','-rdynamic','-fPIC','-fPIC','-o','lib/libnode.so','-Wl,-soname=libnode.so']
        if link_log:
            argv.append('-llog')
        argv.append('@lib/libnode.so.rsp')
        self.log('LIBNODE_LINK_LOG=%s (-llog %s)'%(os.environ.get('LIBNODE_LINK_LOG','1'),'added' if link_log else 'skipped'))
        ok,detail=self.run_simple(idx,argv,expect=librel,timeout=2400,label='link libnode.so')
        if not ok: return False,detail
        readelf=os.path.join(ROOT_ENV['NDK'],'llvm-readelf.exe'); nm=os.path.join(ROOT_ENV['NDK'],'llvm-nm.exe')
        rc,out=self.run_proc([readelf,'-d',librel],timeout=120)
        if rc!=0: return False,'readelf failed\n'+out[-4000:]
        son=[x.strip() for x in out.splitlines() if 'SONAME' in x]
        rc,out2=self.run_proc([nm,'-gD',librel],timeout=300)
        if rc!=0: return False,'nm failed\n'+out2[-4000:]
        toc=son+[' '.join(x.split()[:2]) for x in out2.splitlines() if x.strip()]
        open(outp+'.TOC','w',encoding='ascii',newline='\r\n').write('\n'.join(toc)+'\n')
        self.log('LINK TOC entries=%d soname=%s'%(len(toc),son))
        return True,detail

    def _gen_targets(self,raw=''):
        """Files a generator command can rewrite: everything under out/Release/gen
        plus the outputs declared on this command line (--stamp/--startup_src/
        --embedded_src; torque's -o directory contents live under gen/)."""
        out=[]
        base=os.path.join(self.root,'gen')
        if os.path.isdir(base):
            for dp,_,fns in os.walk(base):
                out.extend(os.path.join(dp,fn) for fn in fns)
        wd=self.root
        pre=re.match(r'cd\s+([^&]+?)\s*&&\s*',raw)
        if pre: wd=os.path.normpath(os.path.join(self.root,pre.group(1)))
        for m in re.finditer(r'--(?:stamp|startup_src|embedded_src)\s+("[^"]+"|\S+)',raw):
            p=collapse(m.group(1).strip('"'))
            if not os.path.isabs(p): p=os.path.normpath(os.path.join(wd,p))
            out.append(p)
        return out

    def _gen_snapshot(self,raw=''):
        """restat basis: {normcase(path): (mtime, size, sha256)} for generator
        outputs, taken before the command runs (t61 incremental mode)."""
        snap={}
        for p in self._gen_targets(raw):
            try:
                st=os.stat(p)
                with open(p,'rb') as f: h=hashlib.sha256(f.read()).hexdigest()
                snap[os.path.normcase(p)]=(st.st_mtime,st.st_size,h)
            except OSError: pass
        return snap

    def _restat_gen(self,before,raw=''):
        """ninja restat semantics for generator outputs: a rewrite that leaves
        content byte-identical must not make downstream compile tasks stale.
        Restore the pre-run mtime of such files (t61 incremental mode)."""
        restored=0
        for p in self._gen_targets(raw):
            k=os.path.normcase(p)
            old=before.get(k)
            if not old: continue
            try: st=os.stat(p)
            except OSError: continue
            if st.st_size!=old[1] or st.st_mtime==old[0]: continue
            try:
                with open(p,'rb') as f: h=hashlib.sha256(f.read()).hexdigest()
            except OSError: continue
            if h==old[2]:
                os.utime(p,(old[0],old[0])); restored+=1
        return restored

    def run(self):
        self.out('executor start root=%s commands=%d jobs=%d'%(self.root,len(self.cmds),self.jobs))
        self.log('executor start root=%s commands=%d jobs=%d'%(self.root,len(self.cmds),self.jobs))
        pending=[]  # compile tasks
        stats={}
        def flush(title):
            nonlocal pending
            if pending:
                ok=self.stage_compiles(pending,title)
                pending=[]
                if not ok: return False
            return True
        for idx,l in enumerate(self.cmds):
            l=l.rstrip('\r\n')
            k=kind(l); stats[k]=stats.get(k,0)+1
            if k in ('host-compile','target-compile'):
                force=any(key in l for key in ('-DV8_EMBEDDER_STRING="','-DOPENSSLDIR="','-DENGINESDIR="','-DMODULESDIR="','-DNODE_ARCH="','-DNODE_PLATFORM="','-DNODE_OPENSSL_SYSTEM_CERT_PATH="'))
                if force: self.counts['rebuilt_quoted']+=1
                pending.append((idx,l,force))
                continue
            if not flush('before[%d]%s'%(idx,k)): return 1
            if k=='touch':
                ok,detail=self.do_touch(idx,l)
            elif k=='cmd-ar':
                ok,detail=self.do_ar(idx,l); self.log(('OK[%d] AR %s' if ok else 'FAIL[%d] AR %s')%(idx,detail))
            elif k in ('host-link','target-link'):
                ok,detail=self.do_link(idx,l,k)
            elif k in ('cmd-python','cmd-other','cmd-copy'):
                snap=None
                if self.incremental:
                    snap=self._gen_snapshot(l)
                ok,detail=self.do_cmd(idx,l,k)
                if ok and snap is not None:
                    n=self._restat_gen(snap,l)
                    self.log('RESTAT[%d] %s restored=%d'%(idx,k,n))
                    detail+=' restat_restored=%d'%n
            elif k=='sh-link':
                ok,detail=self.do_shlink(idx,l)
            else:
                ok,detail=False,'unknown command kind %s: %s'%(k,l[:500])
            if not ok:
                self.counts['failed']+=1
                label='FAIL[%d] kind=%s\n%s'%(idx,k,l)
                p=self.save_fail(idx,label,detail or '(no detail)')
                self.out('FAIL[%d] kind=%s see %s'%(idx,k,p))
                self.log(label+'\n'+(detail or '')[-12000:])
                self.log('SUMMARY counts=%r stats=%r'%(self.counts,stats))
                return 1
            if k not in ('touch',):
                self.out('ok[%d] %s %s'%(idx,k,detail.replace('\n',' ')[:100]))
        if not flush('tail'): return 1
        self.log('DONE counts=%r stats=%r elapsed=%.1fs'%(self.counts,stats,time.time()-self.start))
        self.out('DONE counts=%r elapsed=%.1fs'%(self.counts,time.time()-self.start))
        return 0

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument('--commands',default=r'C:\LOCAL\DSHA\.build\t001_ninja_commands_raw.txt')
    ap.add_argument('--out',default=r'C:\LOCAL\DSHA\.build\node-src\out\Release')
    ap.add_argument('--jobs',type=int,default=14)
    ap.add_argument('--log',default=r'C:\LOCAL\DSHA\.build\t001_exec.log')
    ap.add_argument('--faildir',default=r'C:\LOCAL\DSHA\.build\t001_failures')
    ap.add_argument('--mingw',default=os.environ.get('MINGW_BIN',ROOT_ENV['MINGW']),help='MinGW bin directory')
    ap.add_argument('--ndk-bin',default=os.environ.get('NDK_BIN',ROOT_ENV['NDK']),help='NDK LLVM bin directory')
    ap.add_argument('--git-usr-bin',default=os.environ.get('GIT_USR_BIN',ROOT_ENV['GITBIN']),help='Git for Windows usr/bin directory')
    ap.add_argument('--api',default=os.environ.get('ANDROID_API',ROOT_ENV['API']),help='Android API level')
    ap.add_argument('--abi',default=os.environ.get('LIBNODE_ABI','arm64-v8a'),choices=sorted(TARGETS),help='target ABI (and prebuilt directory name)')
    ap.add_argument('--incremental',action='store_true',
                    help='t61: recompile only tasks whose sources (dep-file aware) are newer than their object; default off keeps the state-based no-op re-run')
    a=ap.parse_args()
    for key in ('commands','out','log','faildir'):
        setattr(a,key,os.path.abspath(getattr(a,key)))
    ROOT_ENV.update(MINGW=os.path.abspath(a.mingw),NDK=os.path.abspath(a.ndk_bin),GITBIN=os.path.abspath(a.git_usr_bin),API=a.api,ABI=a.abi,TRIPLE=TARGETS[a.abi]['triple'])
    cmds=open(a.commands,encoding='utf-8').read().splitlines()
    sys.exit(Build(cmds,a.out,a.jobs,a.log,a.faildir,incremental=a.incremental).run())
if __name__=='__main__':
    main()
