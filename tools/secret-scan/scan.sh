#!/bin/sh
# Dependency-free secret / internal-identifier scan for a tree you are
# about to publish. Prints file:line and the pattern name only -- never
# the matched value. Exit 1 if anything matches.
#
# Usage: sh scan.sh [dir]   (default: .)
set -u
DIR="${1:-.}"
fail=0

scan() {
  name="$1"; pattern="$2"
  hits=$(grep -rInE --exclude-dir=.git --exclude='scan.sh' -e "$pattern" "$DIR" 2>/dev/null | cut -d: -f1,2)
  if [ -n "$hits" ]; then
    fail=1
    echo "MATCH [$name]"
    echo "$hits" | sed 's/^/  /'
  fi
}

scan 'private-key-block' 'BEGIN (RSA |EC |OPENSSH )?PRIVATE KEY'
scan 'aws-access-key' 'AKIA[0-9A-Z]{16}'
scan 'github-token' 'gh[pousr]_[A-Za-z0-9]{20,}'
scan 'generic-api-key' '(api[_-]?key|apikey)["'"'"' ]*[:=]["'"'"' ]*[A-Za-z0-9_\-]{16,}'
scan 'bearer-token' 'Bearer [A-Za-z0-9._\-]{20,}'
scan 'password-assignment' '(password|passwd)["'"'"' ]*[:=]["'"'"' ]*[^"'"'"' ]{8,}'
scan 'keystore-file' '[A-Za-z0-9_-]+\.(keystore|jks)\b'
scan 'ipv4-literal' '\b([0-9]{1,3}\.){3}[0-9]{1,3}\b'
scan 'email-address' '[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}'

if [ "$fail" -eq 0 ]; then
  echo "secret-scan: clean ($DIR)"
else
  echo "secret-scan: FAIL -- review every match; a real secret must be rotated, not just deleted"
fi
exit "$fail"
