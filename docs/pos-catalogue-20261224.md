# Manual POS catalogue reconciliation — 2026-12-24
The owner's PDF has 481 sale-item barcode references after excluding three service/system lines. 480 are mapped one-to-one to existing or new product variants with exact POS retail prices. No stock quantity or purchase cost was imported. Existing online-only offers, purchase/order history and other owner fields remain intact.
 
- Added 39 catalogue products with English, Arabic and French names and label-based descriptions. Existing gift box IDs map to the 10/12/25-piece chocolate date records.
- Restored the explicitly matched cornflour and popcorn records previously hidden by CMS overrides.
- Owner confirmed the 4 L and 4.385 L tin are the same offer. Retained the original 4 L variant ID for existing carts, changed the displayed size to 4.385 L, mapped POS ref 452 and its barcode, and set the single tin to USD 40.
- Barcode values and POS reference identifiers are strings; do not apply EAN-only length/check-digit constraints because the POS includes store-specific codes.
- The admin editor preserves variant IDs and barcode mappings. Search matches a complete barcode exactly.
- New products without verified matching package photography use the existing neutral placeholder.

## Owner review
POS ref 472, barcode 50760728428467, BHAR HAMBURGUR (100 G), USD 1.90, resembles ref 481, BHAR HAMBURGER (100 G), USD 1.85. Ref 481 is mapped and sold; ref 472 is retained here pending confirmation of the distinction. The incomplete ZAATAR WITH NUTS (1 label is mapped to its existing unknown-unit variant, without assuming kilograms.
