# History of article texts

The table `articles_archive` keeps former texts of articles (`articles.body_edited`, the source in Markdown or HTML).

## When a text is archived

- A save that changes the text archives the replaced text, if the replaced text is **at least 1 day old**. More edits on the same day do
  not create more versions.
- Example: T0 is old. Day 1 10:00 edit: T0 is archived. Day 1 10:05 edit: nothing. Day 3 edit: the text of day 1 10:05 is archived.
- A restore always archives the current text, also a new one. A change of a public article by an AI agent ([MCP.md](MCP.md)) does the same.
- An empty text is not archived. A difference only in line ends or in spaces at the start or end of the text is not a change.

Age of the text = time from the last change of the text, stored in `articles.body_edited_time` (author in `body_edited_by`).
`articles.modified` is not used: a save of metadata changes it, an import from Google Docs or Evernote does not. An empty
`body_edited_time` (texts from the time before the archive) means an unknown age, such a text is archived at its first change.

Configuration: `article.archive.minTextAge` in the `config` table, e.g. `1d`, `12h`, `0s` (archive each change). Default `1d`, also for
an invalid value.

## Where

`ArticleUpdateService` is the only place that writes articles. It locks the article, archives the text and updates the article in one
transaction. The article editor (also with a text from the AI agent), restore, import from Google Docs and Evernote and the
synchronisation from a remote database use it. New code that changes `body_edited` must use it too.

## Table

| Column | Meaning |
| --- | --- |
| `article_id` | Article, without a foreign key |
| `body_edited`, `editor` | Text and its format, needed to render it after a restore |
| `valid_from`, `author_id` | When and who wrote the text, empty when it is not known |
| `valid_to`, `replaced_by` | When and who replaced the text |

Rows are only inserted, the application has no code to change or delete them. Versions **stay after the article is deleted**, the
administration does not show them, they can be read by SQL. The last text of a deleted article is not archived.

## Administration

Administrators see a history icon next to "Article body" in the article editor when a version exists. It opens the list of versions,
their comparison with the current text and restore. Restore is a normal save: it renders the text, updates the search index and
the paired Google Document or Evernote note. It restores the text and its format, not the title or other attributes.

An article paired with a Google Document or Evernote note: restore overwrites the external text. Its changes that were not imported yet
(by opening the article in the editor) are not in the history, the confirmation warns about it. When the external document cannot be
written, the restored text is already stored here and the page offers to repeat the restore.
