# Hardware benchmark

Not part of any pull request. This branch only holds a benchmark and the workflow that runs it on GitHub's
runners: it checks out upstream 1.21.4 (`pr/1.21.4/base`) and the parked stack (`claude/project-thread-ooprp1`),
drops the files under `src/test/java` into each, and times both in fresh JVMs.

`tools/run.sh` runs the same thing on any machine from a directory that holds `bench/`, `base/` and `stack/`.
