# Billing Worker: Idempotent Charges

**Status:** Shipped, monitoring
**Owner:** Payments team

## Incident

On 3 November a network partition between the billing worker and Stripe caused
charge requests to time out after Stripe had already processed them. The
worker treated each timeout as a failure and retried, and 212 customers were
charged twice. Refunds were issued within 24 hours, but support handled more
than 400 tickets and two enterprise customers asked for a written explanation.

## Change

Every charge now carries an idempotency key built from the invoice ID and the
attempt number of the billing cycle. Stripe returns the original result when it
sees a key again, so a retried request can no longer create a second charge.

The worker also records each key in the shared Redis cluster (`redis-core`)
with a 24-hour TTL, before sending the request. A crashed worker that restarts
mid-batch checks Redis first and skips invoices it has already sent, instead of
relying on Stripe alone.

Retries now use exponential backoff with jitter, capped at five attempts. After
the fifth failure the invoice goes to a dead-letter queue for manual review
rather than being retried forever.

## Results

- No duplicate charges since the change shipped, including during two smaller
  Stripe incidents in December.
- The dead-letter queue receives two or three invoices a week; all so far were
  cards that had expired.

## Risks and follow-ups

- The 24-hour TTL means a batch that restarts more than a day later could
  resend charges. Stripe's own key check still prevents a double charge, but we
  rely on it entirely in that case.
- At month-end the worker writes about 1.2 million keys to `redis-core` in a few
  hours. Nobody has checked how that peak interacts with other tenants of the
  cluster.
- Nobody is on call for the dead-letter queue yet.
