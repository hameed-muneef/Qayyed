#!/bin/bash
# Key file tests for the issuer: v2 (scrypt+AES-GCM) create/unlock/wrong password, old v1 (PBKDF2 PEM) still read and upgraded, token still verifies. Needs node 18+.
set -eu
cd "$(dirname "$0")"; D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
I() { node qayyid-issuer.mjs "$@" --dir "$D"; }; DEV=0123456789abcdef0123
export QAYYID_PASSPHRASE='correct horse battery'
I keygen >/dev/null
grep -q '"kdf":"scrypt"' $D/private-key.pem || { echo FAIL not v2; exit 1; }
! grep -q "BEGIN" $D/private-key.pem || { echo FAIL pem in v2; exit 1; }
T=$(I issue --device $DEV --plan month --yes | grep -oE 'ey[A-Za-z0-9_.-]+\.[A-Za-z0-9_.-]+\.[A-Za-z0-9_-]+' | head -1)
I verify --token "$T" --device $DEV | grep -q '^صحيح' || { echo FAIL v2 token does not verify; exit 1; }
QAYYID_PASSPHRASE=wrong-pass-123 I check >/dev/null 2>&1 && { echo FAIL wrong pass accepted; exit 1; }
# tampered file must be refused
cp $D/private-key.pem $D/good
node -e "const fs=require('fs');const f=JSON.parse(fs.readFileSync('$D/private-key.pem','utf8'));const b=Buffer.from(f.ct,'base64');b[0]^=1;f.ct=b.toString('base64');fs.writeFileSync('$D/private-key.pem',JSON.stringify(f))"
I check >/dev/null 2>&1 && { echo FAIL tampered file accepted; exit 1; }
cp $D/good $D/private-key.pem
# move --json must put the token JSON on stdout alone, with the Arabic note on stderr, so a script can pipe it
I move --from $DEV --to 0123456789abcdef0124 --json > $D/move.json 2> $D/move.err
node -e "const j=JSON.parse(require('fs').readFileSync('$D/move.json','utf8'));if(!j.token)process.exit(1)" || { echo FAIL move --json stdout is not JSON alone; exit 1; }
grep -q 'ملحوظة' $D/move.err || { echo FAIL move note missing from stderr; exit 1; }
I verify --token "$(node -e "process.stdout.write(JSON.parse(require('fs').readFileSync('$D/move.json','utf8')).token)")" --device 0123456789abcdef0124 | grep -q '^صحيح' || { echo FAIL moved token does not verify; exit 1; }
# old format: make a v1 file for the same key, then it must still unlock and get upgraded
node -e "
const c=require('crypto'),fs=require('fs');const f=JSON.parse(fs.readFileSync('$D/private-key.pem','utf8'));
const k=c.scryptSync(process.env.QAYYID_PASSPHRASE,Buffer.from(f.salt,'base64'),32,{N:f.N,r:f.r,p:f.p,maxmem:512<<20});
const h={v:f.v,kdf:f.kdf,N:f.N,r:f.r,p:f.p,salt:f.salt,iv:f.iv,kid:f.kid};
const d=c.createDecipheriv('aes-256-gcm',k,Buffer.from(f.iv,'base64'));d.setAAD(Buffer.from(JSON.stringify(h)));d.setAuthTag(Buffer.from(f.tag,'base64'));
const der=Buffer.concat([d.update(Buffer.from(f.ct,'base64')),d.final()]);
const key=c.createPrivateKey({key:der,format:'der',type:'pkcs8'});
fs.writeFileSync('$D/private-key.pem',key.export({type:'pkcs8',format:'pem',cipher:'aes-256-cbc',passphrase:process.env.QAYYID_PASSPHRASE}));"
grep -q 'BEGIN ENCRYPTED PRIVATE KEY' $D/private-key.pem || { echo FAIL v1 setup; exit 1; }
I check | grep -q ok || { echo FAIL v1 unlock; exit 1; }
grep -q '"kdf":"scrypt"' $D/private-key.pem || { echo FAIL v1 not upgraded; exit 1; }
T2=$(I issue --device 89abcdef012345678901 --plan month --yes | grep -oE 'ey[A-Za-z0-9_.-]+\.[A-Za-z0-9_.-]+\.[A-Za-z0-9_-]+' | head -1)
I verify --token "$T2" --device 89abcdef012345678901 | grep -q '^صحيح' || { echo FAIL token after upgrade; exit 1; }
echo "KEYFILE TESTS OK"
