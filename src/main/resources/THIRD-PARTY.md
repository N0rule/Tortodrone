# Dependency notices

The Tortodrone JAR bundles the PostgreSQL JDBC driver **42.7.14** for talking to any PostgreSQL 17 (or compatible) server, and by default also bundles a private PostgreSQL 17 server that the deployment runs itself. See [Bundled PostgreSQL server](#bundled-postgresql-server).

- Upstream: https://jdbc.postgresql.org/
- Artifact: https://repo.maven.apache.org/maven2/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar
- SHA-256: `73914527305a40cce504b0d3d90b23caf565136912d607ae8ae7c5895512332c`

The driver is distributed under the BSD 2-Clause license, reproduced in
`licenses/postgresql.txt` inside each executable JAR. Its bundled license/notice
files are retained in `META-INF/`.

The pinned Gradle dependency is verified by `gradle/verification-metadata.xml` and cached in
Gradle user home. Changing the driver requires updating the version and digest,
reviewing upstream license notices, and checking the packaged server.

## Bundled PostgreSQL server

Unless a deployment selects `storage-mode: external`, Tortodrone runs a private PostgreSQL
**17.12** server from binaries carried in the JAR (`data/postgres/` on first start). Nothing is
downloaded at runtime. A normal build bundles the server for the platform that built it; the
release archive bundles all five supported platforms. This repository pins and verifies every
artifact below.

| Artifact | SHA-256 |
| --- | --- |
| `io.zonky.test:embedded-postgres:2.2.3` | `dddadc65a7d097da413ef04360135f8252f5124f982e6b0cff619a862653e143` |
| `embedded-postgres-binaries-linux-amd64:17.12.0` | `7a8951dc117490f2d4161600836c8b1055306aff86e0a472aad55457651e5cbd` |
| `embedded-postgres-binaries-linux-arm64v8:17.12.0` | `b1b880df7027b711852b6fb64d8ceb4d149e1d02bc5fc7665b6af881c64d0fdc` |
| `embedded-postgres-binaries-windows-amd64:17.12.0` | `bebadbe868ed53adb1c12033a381e41005915205ea9fedaa2349f5467fa7016b` |
| `embedded-postgres-binaries-darwin-amd64:17.12.0` | `aa639f96ffc1358a6191364835d93a8739289cee01d95ff1eab54ffe365625a8` |
| `embedded-postgres-binaries-darwin-arm64v8:17.12.0` | `31fcf0b329fa909e050c1bc615bdb0fd6180add1043c2612f5acd5a086449c0b` |

- Upstream launcher: https://github.com/zonkyio/embedded-postgres (Apache License 2.0).
- Upstream database: https://www.postgresql.org/ (PostgreSQL License, reproduced in
  `licenses/postgresql-server.txt`). The binary JARs contain no license file, so the license is
  shipped here.

Startup and cluster control use `org.apache.commons:commons-compress:1.28.0`,
`org.apache.commons:commons-lang3:3.22.0`, and `commons-codec:commons-codec:1.23.0` (Apache
License 2.0, `licenses/apache-2.0.txt`), plus `org.tukaani:xz:1.12` (public domain) to unpack
the compressed server archives. The launcher logs through SLF4J
(`org.slf4j:slf4j-api:1.7.36` and `org.slf4j:slf4j-nop:1.7.36`, MIT License,
`licenses/slf4j.txt`), bound to a no-op logger so it stays out of the server console.

These artifacts are pinned and verified by `gradle/verification-metadata.xml`; updating a
version or platform requires regenerating the digests and reviewing upstream notices.

## JLine terminal editing

The JAR also bundles JLine **4.4.7** (`jdk11` artifact), tested on Java 25. It supplies interactive terminal editing and
bounded command history; its native terminal libraries are included.

- Upstream: https://github.com/jline/jline3
- Artifact: https://repo.maven.apache.org/maven2/org/jline/jline/4.4.7/jline-4.4.7-jdk11.jar
- SHA-256: `091c6aaf65de86d4106528a626fe1d9daebcd2313102d6f7e484700846d0e63d`

JLine uses the BSD 3-Clause license, included in each JAR as `licenses/jline.txt`.
Gradle verifies the pinned artifact using `gradle/verification-metadata.xml`. CLI automation
with redirected stdin uses plain input and does not require a native terminal.

## YAML

The JAR bundles SnakeYAML **2.5**, Apache License 2.0, for bounded data-only YAML parsing. Upstream: https://bitbucket.org/snakeyaml/snakeyaml. The artifact is pinned in `gradle/verification-metadata.xml`. The complete Apache license text is included as `licenses/apache-2.0.txt` inside the JAR and portable ZIP. Third-party licenses are independent of Tortodrone's noncommercial license.
