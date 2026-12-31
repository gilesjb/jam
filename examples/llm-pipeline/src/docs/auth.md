# Auth Service: Session Storage Migration

**Status:** Shipped to production, rollout complete
**Owner:** Identity team

## Background

Sessions were stored in the `sessions` table in the primary Postgres cluster.
Every authenticated request did a primary-key lookup on that table, and expired
rows were removed by a nightly cleanup job. At peak traffic the sessions table
accounted for about 40% of read queries on the primary, and the cleanup job's
long `DELETE` regularly caused replication lag of 30 seconds or more on the
read replicas.

## Change

Session tokens now live in the shared Redis cluster (`redis-core`), keyed by
token hash. Each key is written with a 15-minute TTL, and the TTL is refreshed
on every authenticated request, so an active user stays signed in while an idle
session expires on its own. The nightly cleanup job has been deleted.

Refresh tokens are unchanged and still live in Postgres, because they last 30
days and must survive a Redis restart.

## Results

- p99 latency of the auth check fell from 18 ms to 2 ms.
- Read load on the Postgres primary dropped by roughly a third.
- Replication lag spikes from the cleanup job are gone.

## Risks and follow-ups

- If `redis-core` is unavailable, every user is signed out at once. Clients
  recover by using their refresh token, which causes a burst of token-refresh
  traffic against Postgres. We have not load-tested that burst yet.
- `redis-core` memory use rose from 9 GB to 14 GB of its 24 GB limit. Capacity
  planning for the cluster should now include session growth.
- Security asked for an audit of which services can read the session keyspace,
  since `redis-core` is shared with other teams.
