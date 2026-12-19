# Secret scan

A small grep-based scan used to audit this repository before every
publish. It reports `file:line` and the pattern name, never the
matched value, and exits non-zero on any hit.

```bash
sh scan.sh .        # scan current tree
sh scan.sh path/to/tree
```

Patterns cover private-key blocks, common token shapes, password
assignments, keystore references, IPv4 literals, and email addresses.
It is a safety net, not a proof: review matches by hand, and treat
any real secret that was ever committed as compromised.

Note: documentation examples of IP addresses or email addresses
will match those patterns. That is intentional — a human confirms
each one is only an example.
