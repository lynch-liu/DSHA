tail -3 files/dsh-home/engine-stdout.log
echo ---
curl -s -o /dev/null -w "connect=%{http_code}
" "http://127.0.0.1:41445/connect?token=LhJIMV1Caf_n5LuT_kq3UF3vYS75vIjlpjSjfvtk16U"