-- Where a tutor sets out from and how far they travel, instead of a list of districts (plan 2026-12-24-teaching-range).
-- areas and tutor_areas stay for now, unused.
ALTER TABLE tutor_profiles
    ADD COLUMN origin_lat       double precision CHECK (origin_lat BETWEEN 8 AND 23.5),
    ADD COLUMN origin_lng       double precision CHECK (origin_lng BETWEEN 102 AND 109.6),
    ADD COLUMN origin_ward      varchar(100),
    ADD COLUMN origin_province  varchar(100),
    ADD COLUMN travel_radius_km integer CHECK (travel_radius_km BETWEEN 2 AND 20),
    ADD CONSTRAINT tutor_profiles_travel_whole CHECK (num_nulls(origin_lat, origin_lng, origin_ward, origin_province, travel_radius_km) IN (0, 5));

-- Everything is measured from here, a grid of 0.002 degrees (at most 0.16 km away): however often someone searches, they find a square
-- of about 220 m and not the tutor's door. The web draws its circle around the same point (features/places/place.ts).
ALTER TABLE tutor_profiles
    ADD COLUMN match_lat double precision GENERATED ALWAYS AS ((round((origin_lat / 0.002)::numeric) * 0.002)::double precision) STORED,
    ADD COLUMN match_lng double precision GENERATED ALWAYS AS ((round((origin_lng / 0.002)::numeric) * 0.002)::double precision) STORED;

-- Straight line in km. least(): rounding may bring two opposite points just over 1.
CREATE FUNCTION distance_km(lat1 double precision, lng1 double precision, lat2 double precision, lng2 double precision) RETURNS double precision
    LANGUAGE sql IMMUTABLE STRICT PARALLEL SAFE AS $$
    SELECT 2 * 6371 * asin(sqrt(least(1, sin(radians(lat2 - lat1) / 2) ^ 2
        + cos(radians(lat1)) * cos(radians(lat2)) * sin(radians(lng2 - lng1) / 2) ^ 2)))
$$;
