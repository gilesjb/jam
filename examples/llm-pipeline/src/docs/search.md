# Search Indexer: Quantized Embeddings

**Status:** Shipped behind a flag, 100% of traffic
**Owner:** Search team

## Background

The semantic search index held about 80 million document embeddings as
768-dimension float32 vectors. The index needed 230 GB of RAM across six
memory-optimized nodes, and it was growing by roughly 8% a month. At that rate
we would need two more nodes before the end of the quarter.

## Change

Embeddings are now stored as int8 using per-dimension scalar quantization.
Each dimension is scaled into the range -127 to 127 using minimum and maximum
values computed from a sample of one million documents. The original float32
vectors are kept in object storage, so the index can be rebuilt with different
settings without recomputing embeddings.

Queries run in two stages. The first stage finds the top 200 candidates using
the int8 vectors. The second stage re-scores those candidates against their
float32 vectors, fetched from a small cache, and returns the top 20.

## Results

- Index RAM fell by 60%, from 230 GB to 92 GB, and two of the six nodes were
  released.
- Recall@20 on the offline evaluation set dropped from 0.941 to 0.936. A
  two-week A/B test showed no measurable change in click-through rate.
- p95 query latency rose from 41 ms to 47 ms, mostly from the re-scoring step.

## Risks and follow-ups

- The quantization ranges were fitted once. If the document mix shifts, for
  example after the planned import of support tickets, recall may degrade
  without any alert. We need a scheduled recall check.
- The float32 re-scoring cache is an in-process LRU. Moving it to `redis-core`
  was proposed to share it across nodes, but that would add about 6 GB to a
  cluster that other teams are already growing.
