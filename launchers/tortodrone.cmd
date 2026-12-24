@echo off
rem Start Tortodrone with ZGC. Generational ZGC keeps memory-cleanup pauses below a
rem millisecond, so scene ticks are not frozen mid-combat.
java -XX:+UseZGC -jar "%~dp0tortodrone.jar" %*
