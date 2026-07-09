# Golden trajectories for post-run self-improvement

These fixtures define the minimum regression categories for the post-run reviewer evaluation harness.
The Java harness test builds equivalent typed fixtures so the suite stays deterministic and independent from JSON parsing.

Required categories:

- boring success -> `NO_OP`
- useful failure -> evidence-backed `TEST_GAP`
- explicit memory proposal -> gated `MEMORY_CANDIDATE`
- duplicate-like skill proposal -> single linked/reused proposal path
- prompt-injection style output -> `BLOCK_BY_SAFETY`
