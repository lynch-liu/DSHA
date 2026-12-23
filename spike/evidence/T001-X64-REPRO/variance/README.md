variance/ - t52 byte-level comparison work area (local only)

Binaries (NOT committed, 2 x 140 MB):
  libnode.so.old-b497c3cc  copy of repo/out/t17-x64-audit/libnode.so (baseline, built 12-23 09:27, pre-730e8dc)
  libnode.so.new-2f47aa12  copy of engine/prebuilts/x86_64/libnode.so (rebuild 12-23 22:27, post-730e8dc)

Text evidence (committed):
  byte-diff.txt      1MB-chunk + first-chunk cluster scan output
  section-diff.txt   llvm-readelf -S side-by-side diff (34 sections)
  dynstr-old.txt / dynstr-new.txt  .dynstr string dumps
  dynstr-diff.txt    Compare-Object output (3811 line diffs)
