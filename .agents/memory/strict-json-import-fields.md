---
name: Strict JSON import fields
description: Validation rules for optional fields in user-imported preset JSON.
---

Optional JSON fields may have defaults only when they are absent. If a field is
present, its type and value must be validated before applying a default-like
sentinel. Validate numeric bounds before narrowing into a smaller in-memory
type, and normalize parser-library errors at the import boundary.

**Why:** JSON convenience helpers such as `optInt`, `optLong`, and `optBoolean`
can turn malformed present values into valid-looking defaults, allowing damaged
or hostile imports to bypass later semantic validation.

**How to apply:** At import boundaries, use strict typed readers for present
strings, arrays, booleans, and whole numbers, then run the shared semantic
validator before narrowing, merging, or converting imported data.

In Presets.kt this is a concrete trio per field: `put` on write (~:297),
`optionalString` on read (~:375), and a validation check on import (~:524, e.g.
the package-name regex for `open_app`). New optional step fields must follow
that write/read/validation trio; presets persist `open_app` fully today.
