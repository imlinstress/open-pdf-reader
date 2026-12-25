# Signing keystore

`open-pdf-reader.jks` is intentionally **not** committed to this repository.

`build.sh` looks for `keystore/open-pdf-reader.jks` (override with `KEYSTORE`,
`KS_ALIAS`, `KS_PASS` environment variables). To generate a local key:

```bash
keytool -genkeypair -v -keystore keystore/open-pdf-reader.jks \
    -alias openpdfreader -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Open PDF Reader, OU=Local, O=Open Source, L=NA, ST=NA, C=US"
```

The published v1.0.2 APK was signed with a certificate whose SHA-256 is
`8e38eecf26829104f7cc310c46da7d92f4da2ca94bae16b8fac27d9abbf3e2c5`.
Keep the same key for future releases so existing installs can upgrade without
uninstalling.
