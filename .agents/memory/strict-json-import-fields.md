---
name: Strict JSON import fields
description: Validation rules for optional fields in user-imported preset JSON.
---

Optional JSON fields may have defaults only when they are absent. If a field is
present, its type and value must be validated before applying a default-like
sentinel.

**Why:** JSON convenience helpers such as `optInt`, `optLong`, and `optBoolean`
can turn malformed present values into valid-looking defaults, allowing damaged
or hostile imports to bypass later semantic validation.

**How to apply:** At import boundaries, use strict typed readers for present
strings, booleans, and whole numbers, then run the shared semantic validator
before merging or converting imported data.
