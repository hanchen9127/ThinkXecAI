---
doc_id: FX-DOC-010
title: "Ticket: station shows full but is empty"
doc_type: support_case
authority: canonical
product_areas: [stations]
api_versions: [v2]
effective_from: 2026-04-10
effective_to: null
supersedes: []
rule_ids: []
language: en
---
# Ticket: station shows full but is empty

A station reported no free docks while it was empty.

## Symptoms

Ending a ride at the station failed with `STATION_FULL`.

## Resolution

The station's sensor was reset; its status was correct again after five minutes.
