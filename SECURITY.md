# Security

A keyboard sees everything you type, so security reports come first.

**Please report privately:** use [Report a vulnerability](https://github.com/mdadeel/Keyora/security/advisories/new) on GitHub, not a public issue. Say which version you used and how to reproduce the problem.

Only the [latest release](https://github.com/mdadeel/Keyora/releases/latest) gets fixes.

## Check that an APK is genuine

Every release since 1.1.0 is signed with the same key. Compare the certificate with:

```bash
apksigner verify --print-certs keyora-1.3.0.apk
```

SHA-256: `2ea7c120cdbbd6d63565495824a6c7587cf1ce8ac60118b380c858a354f25d1b`

Android refuses to update Keyora with an APK signed by anyone else.
