-- Production has the audit columns of roles nullable, other databases have them NOT NULL and the application requires the values.
-- Reason: missing values are filled in first, so SET NOT NULL cannot fail on existing data.
-- '0' is the user ID that the application uses for roles created at its start (AssetAttributes.EMPTY_ID).
UPDATE roles SET
    created = coalesce(created, modified, now()),
    created_by = coalesce(created_by, '0'),
    modified = coalesce(modified, created, now()),
    modified_by = coalesce(modified_by, created_by, '0')
WHERE created IS NULL OR created_by IS NULL OR modified IS NULL OR modified_by IS NULL;
ALTER TABLE roles
    ALTER COLUMN created SET NOT NULL,
    ALTER COLUMN created_by SET NOT NULL,
    ALTER COLUMN modified SET NOT NULL,
    ALTER COLUMN modified_by SET NOT NULL;

-- 40 characters are not enough for Office files, e.g. the type of .docx has 71 characters and its upload failed.
ALTER TABLE media ALTER COLUMN content_type TYPE VARCHAR(255);
