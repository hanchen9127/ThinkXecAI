---
doc_id: FX-DOC-009
title: "Ticket: charged twice for one ride"
doc_type: support_case
authority: canonical
product_areas: [rides, billing]
api_versions: [v2]
effective_from: 2026-04-02
effective_to: null
supersedes: []
rule_ids: [FX-RULE-002]
language: en
---
# Ticket: charged twice for one ride

A rider was charged twice for the same ride.

## Symptoms

Two charges of the same amount appear one minute apart.

## Resolution

The second end request was retried by the app; the duplicate charge was refunded.
