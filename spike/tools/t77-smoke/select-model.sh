COOKIE="dsh-auth-KD0GGJ-fTuPOAMUQZUdDGmZ7r4GWQiEp0xRYjvSXWb8=v2.eyJ2ZXJzaW9uIjoyLCJhdXRob3JpdHkiOiIxMjcuMC4wLjE6NDE0NDUiLCJpZCI6IjZlODY4YjljLThiNDUtNDYxNi1iYTMyLTc3YzU1MzRlYWM0OSIsImlzc3VlZEF0IjoxNzk4MjA1MzAwMjI2LCJleHBpcmVzQXQiOjE4MDA3OTczMDAyMjZ9.XUCkYmhw5Vwdn1rTWqw3aVKvhTwIrgipQ8WTsKovDxQ"
SID="session-f1d5cae9-947b-4136-8782-438e7da1d45a"
echo '== selectModel =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"sm1\",\"method\":\"session/selectModel\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\",\"provider\":\"deepseek\",\"model\":\"fake-deepseek\"}}}}" http://127.0.0.1:41445/api/session/selectModel

echo ''; echo '== state after =='
curl -s -X POST -H "Content-Type: application/json" -H "Cookie: $COOKIE" -d "{\"type\":\"client-request\",\"rpcId\":\"st1\",\"method\":\"session/state\",\"payload\":{\"args\":{\"request\":{\"sessionId\":\"$SID\"}}}}" http://127.0.0.1:41445/api/session/state | head -c 1200