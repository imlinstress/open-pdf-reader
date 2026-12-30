# Signing keystore

Signing keystores are intentionally **not** committed to this repository or
included in any release asset. This device keeps its keys in the local-only
folder `~/.signing-keys` (outside all git repositories).

`build.sh` defaults to `~/.signing-keys/open-pdf-reader.jks` and can be
overridden with `KEYSTORE`, `KS_ALIAS`, `KS_PASS` environment variables. For a
fresh independent key:

```bash
keytool -genkeypair -v -keystore ~/.signing-keys/open-pdf-reader.jks \
    -alias openpdfreader -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Open PDF Reader, OU=Local, O=Open Source, L=NA, ST=NA, C=US"
```

Versions v1.0.2 through v1.3.1 were signed with the certificate whose SHA-256
is `8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`;
that key file was lost, so new releases signed with a different key require
uninstalling the previous installation first. See [REBUILD.md](../REBUILD.md).
