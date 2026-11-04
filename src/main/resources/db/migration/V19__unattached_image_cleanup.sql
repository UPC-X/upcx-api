-- Bounded cleanup of uploads abandoned before publication, without scanning every listing for each image.
CREATE INDEX images_listing_age ON images(created_at,id) WHERE purpose='listing';
CREATE INDEX listing_images_image ON listing_images(image_id);
CREATE INDEX listings_cover_image ON listings(image_id);
