---
doc_id: FX-DOC-003
title: "Rides API"
doc_type: api_reference
authority: canonical
product_areas: [rides]
api_versions: [v2]
effective_from: 2026-03-01
effective_to: null
supersedes: []
rule_ids: []
language: en
---
# Rides API

The rides API starts and ends rides for an account.

## Start a ride

`POST /v2/rides` with a `bikeId` starts a ride and answers with the ride's id.

## End a ride

`POST /v2/rides/{id}/end` with a `stationId` ends the ride.

### Error codes

`RIDE_NOT_FOUND` means the ride id is unknown. `STATION_FULL` means the station has no free dock.
