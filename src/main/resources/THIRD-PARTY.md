# Dependency notices

The Tortodrone JAR bundles the PostgreSQL JDBC driver **42.7.14**, which connects to a
PostgreSQL 17 (or compatible) server that the operator runs. No database server is bundled.

- Upstream: https://jdbc.postgresql.org/
- Artifact: https://repo.maven.apache.org/maven2/org/postgresql/postgresql/42.7.14/postgresql-42.7.14.jar
- SHA-256: `73914527305a40cce504b0d3d90b23caf565136912d607ae8ae7c5895512332c`

The driver is distributed under the BSD 2-Clause license, reproduced in
`licenses/postgresql.txt` inside each executable JAR. Its bundled license/notice
files are retained in `META-INF/`.

The pinned Gradle dependency is verified by `gradle/verification-metadata.xml` and cached in
Gradle user home. Changing the driver requires updating the version and digest,
reviewing upstream license notices, and checking the packaged server.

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
