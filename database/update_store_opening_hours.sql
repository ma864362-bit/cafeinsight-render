-- Select the CafeInsight database in TiDB before running.
-- This updates every store, including stores hidden from Store Management.
UPDATE STORES
SET opening_hours = '07:00 ~ 23:00';

SELECT store_id, store_name, opening_hours
FROM STORES
ORDER BY store_id;
