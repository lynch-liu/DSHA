curl -s -m 5 -o /dev/null -w "reverse8787=%{http_code}
" http://127.0.0.1:8787/models -X POST -d "{}"