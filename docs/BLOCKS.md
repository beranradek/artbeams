# Markdown with blocks

Format of an article for pages with a richer layout (`articles.editor = 'blocks'`). The source stays in `articles.body_edited`.

```markdown
::: cards layout="list"
## Heading

### Card {icon=sun}
Text
:::
```

A list of all blocks with samples is in the administration: `/admin/articles/blocks-help`.

## Rules

- A text outside of blocks is the block `text`, so ordinary Markdown is a correct text. A block cannot be in another block.
- HTML is printed as text. `{...}` accepts only `.text-box`, `.text-box-bordered`, `.text-box-bordered-only` and `.centered`.
- `images` can have a heading and a text above the photos. With `gallery="true"` a click opens a large view with arrows.
- `images layout="pages"` shows whole pages of a document (no crop), it has the large view by default (`gallery="false"` turns it off).
  5 or 6 pages are in rows of 3, on a phone in rows of 2. A heading and a lead sentence can be above them.
- `band effect="fixed"` keeps the photo in its place while the page scrolls. It works on a computer only, a phone and a visitor with reduced
  motion see an ordinary band. The photo fills the whole window, so it must be about 1920 px wide.
- `facts` is a strip. `facts layout="inline"` is one small line, it shows only the headings (`###`), with a dot or `{icon=check}`.
- Images are only from `/media/` and `/static/images/`. Links are `https://`, `http://`, `mailto:`, `/page` and `#part`.
- Errors stop the save. Warnings do not (missing image, unfinished text `[Doplňte ...]`, block without data).
- External ID must be empty: an external document has no blocks. The text can have 100,000 characters.

## Page of a product

An article with the slug of a product is the page of this product. It can also use the sale blocks, for example `hero` and `price`.
Create the product before the article is public: a product cannot get the slug of a public article.

- `{{price}}`, `{{priceRegular}}`, `{{returnDays}}` and `{{productTitle}}` show current data of the product.
- The page has one state: for sale, coming soon, or free. It decides about the button, notice or form.
- `offer notifyButton="..."` changes the notice before the release to a form for an e-mail address. The text of `offer` is the heading and
  text of the form, `notifyDone` is the message after it was sent, it must ask the visitor to open our e-mail. The visitor confirms the
  address by a link in our e-mail (template `release-notification-confirmation`), only then it goes to the MailerLite group of the product
  ("Waitlist mailing group id"). Without the group, only the text is shown. Texts of the confirmation page: localisations
  `release-notification.confirmation.*`. The confirmation is also recorded in `consents` (news, origin is the product).
- A person who unsubscribed before is subscribed again by the confirmation (`resubscribe` in the MailerLite API). An address with the status
  bounced or junk is never activated, the visitor sees `release-notification.confirmation.refused` and no consent is recorded.
- The e-mail takes the sender from the configuration: `mailer.sender.name`, `mailer.sender.address` (empty after the installation),
  `web.name`, `web.baseUrl`. All e-mail templates can use them, see the help on the page of e-mail templates.
- The link is valid 2 days (`auth_code`), the next night job deletes the address. Limits: 3 e-mails a day to one address for one product,
  20 requests an hour from one IP address.
- This form is on the page once: in the last `cta`, or in `hero`. Other places have a button that leads to it.
- `facts layout="hero"` puts the small line under the button in `hero`, the block can be anywhere in the text. In an
  ordinary article it is the same as `inline`.
- `testimonials` and `faq` show data edited at the product. Without data they are not shown.
- `testimonials` shows two testimonials at a time on a computer and one on narrower screens (`perPage="1"`: always one). It changes them
  after 15 seconds (`interval="20"`), until the visitor chooses. An odd number ends with the last two. `layout="grid"` shows all.
- Questions and answers of `faq` are shown as they are edited, without added quotation marks.
- The consent under the form before the release is the localisation `release-notification.consent` (HTML). It is
  delivered with the application. When it is empty, the form has the same consent as the free products.
- The page is made from `body_edited` for each request. `articles.body` has only simple HTML of the texts, without product data.

An ordinary article is stored complete in `articles.body`. A change of the templates needs a new save of the article.

## Code

| Part | Place |
| --- | --- |
| Parser, validator, strict Markdown, general blocks | package `blocks`, `templates/blocks` |
| Sale blocks and the page of a product | package `salespages`, `templates/salespages` |
| Choice between an article and a product page, save, preview | `ArticleBlocksService`, `ArticlePreviewController` |
| Look and behaviour | `static/css/blocks.css`, `static/js/blocks.js` |
| Editor | `static/js/markdown-toolbar.js`, `static/js/blocks-preview.js` |

New block: add its type to a `BlockTypeProvider`, a sample to `resources/blocks/samples/<name>.md` and its look to the macros and CSS.
