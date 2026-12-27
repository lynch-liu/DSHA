n=$(grep -n 'host-authentication-token' files/dsh-home/.credentials.yaml | head -1 | cut -d: -f1)
echo firstline=$n
if [ -n "$n" ]; then
  head -n $((n-1)) files/dsh-home/.credentials.yaml > files/dsh-home/tmp/cred.clean
  cp files/dsh-home/tmp/cred.clean files/dsh-home/.credentials.yaml
fi
wc -l files/dsh-home/.credentials.yaml
grep -c host-authentication-token files/dsh-home/.credentials.yaml || true
tail -3 files/dsh-home/.credentials.yaml