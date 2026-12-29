-- History of article texts. Rows are only inserted, the application never changes or deletes them. There is no foreign key,
-- so the versions stay also when the article is deleted.
CREATE TABLE IF NOT EXISTS articles_archive (
    id VARCHAR(40) NOT NULL PRIMARY KEY,
    article_id VARCHAR(40) NOT NULL,
    body_edited TEXT NOT NULL,
    editor VARCHAR(16) DEFAULT NULL,
    valid_from timestamp DEFAULT NULL,
    valid_to timestamp NOT NULL,
    author_id VARCHAR(40) DEFAULT NULL,
    replaced_by VARCHAR(40) NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_articles_archive_article ON articles_archive (article_id, valid_to DESC);
-- Last change of body_edited and its author. The column "modified" cannot be used: it changes also when only other attributes are saved.
-- NULL = not known (texts from the time before this migration), such a text is archived at its first change.
ALTER TABLE articles ADD COLUMN IF NOT EXISTS body_edited_time timestamp DEFAULT NULL;
ALTER TABLE articles ADD COLUMN IF NOT EXISTS body_edited_by VARCHAR(40) DEFAULT NULL;
