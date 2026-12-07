---
doc_id: FX-DOC-004
title: "Stations API"
doc_type: api_reference
authority: canonical
product_areas: [stations]
api_versions: [v1, v2]
effective_from: 2026-01-01
effective_to: null
supersedes: []
rule_ids: []
language: en
---
# Stations API

The stations API reads the state of every docking station.

## List stations

`GET /v2/stations` lists stations with their free docks and available bikes.

## 站点状态

`GET /v2/stations/{id}/status` 返回站点的空闲车位数量和可用单车数量。
