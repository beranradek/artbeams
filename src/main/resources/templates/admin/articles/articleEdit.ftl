<#import "/adminLayout.ftl" as layout>
<#import "/forms.ftl" as forms>
<#import "/adminComponents.ftl" as c>
<@layout.page>
<#if errorMessage??>
  <div class="alert alert-danger" role="alert">${errorMessage}</div>
</#if>

<#if blockErrors?has_content>
  <div class="alert alert-danger" role="alert">
    <strong>The article was not saved. Correct these mistakes in the text:</strong>
    <ul class="mb-0">
      <#list blockErrors as problem><li>Line ${problem.line?c}: ${problem.message}</li></#list>
    </ul>
  </div>
</#if>

<#if infoMessage??>
  <div class="alert alert-info" role="status">${infoMessage}</div>
</#if>

<#assign fields = editForm.fields>

<form action="/admin/articles/save" method="POST" enctype="multipart/form-data" class="form-article-edit">
  <h1>${fields.title.value!}</h1>
  <input type="hidden" name="${fields.id.name}" value="${fields.id.value!}"/>
  <input type="hidden" name="${_csrf.parameterName}" value="${_csrf.token}"/>
  <div class="admin-field-grid">
    <div class="admin-field">
      <label for="article-slug">Slug</label>
      <input type="text" id="article-slug" class="form-control" name="${fields.slug.name}" value="${fields.slug.value!}"/>
    </div>
    <div class="admin-field">
      <label for="article-title">Title</label>
      <input type="text" id="article-title" class="form-control" name="${fields.title.name}" value="${fields.title.value!}"/>
    </div>
    <div class="admin-field">
      <label for="article-image">Image</label>
      <input type="text" id="article-image" class="form-control" name="${fields.image.name}" value="${fields.image.value!}"/>
      <input type="file" class="form-control" name="${fields.file.name}" aria-label="Image file to upload"/>
    </div>
  </div>

  <div class="admin-field mb-3">
    <label for="${fields.perex.elementId}">Perex</label>
    <textarea name="${fields.perex.name}" id="${fields.perex.elementId}" rows="2" class="form-control">${fields.perex.value!}</textarea>
  </div>

  <div class="container">
  <div class="row">
    <div class="col-sm-6">
        <button type="submit" name="save" accesskey="s" class="btn btn-secondary btn-sm align-right">Save</button>
        <div class="align-left d-flex align-items-center gap-2">
          <label for="markdown-content">Article body</label>
          <#if hasHistory!false>
            <a href="/admin/articles/${fields.id.value}/history" id="article-history-link" class="admin-icon-btn" title="History of the text" aria-label="History of the text"><@c.icon "history"/></a>
          </#if>
        </div>
        <div id="markdown-toolbar" class="md-toolbar" role="toolbar" aria-label="Markdown formatting" data-block-samples="${blockSamplesJson!"[]"}"></div>
        <textarea name="${fields.bodyEdited.name}" id="markdown-content" class="md-toolbar-textarea" rows="32">${fields.bodyEdited.value!}</textarea>
        <button type="submit" name="save" accesskey="s" class="btn btn-secondary btn-sm align-right">Save</button>
    </div>
    <div class="col-sm-6">
        <#-- Preview of HTML rendered from markdown -->
        <div>
            <a href="https://commonmark.org/help/">CommonMark markdown syntax</a>
            <#if xlat['markdown.examples.url']??>
            | <a href="${xlat['markdown.examples.url']?no_esc}">${xlat['markdown.examples.title']?no_esc}</a>
            </#if>
        </div>
        <#-- Reason: without allow-scripts and allow-forms the text cannot run a script or send a form with the token of the administration. -->
        <iframe id="html-preview" class="html-preview" title="Preview of the text" sandbox="allow-same-origin"></iframe>
        <#-- Preview of a text with blocks, made by the server -->
        <div id="blocks-preview" class="blocks-preview" hidden>
          <div class="blocks-preview__bar">
            <div class="btn-group btn-group-sm" role="group" aria-label="Width of the preview">
              <button type="button" class="btn btn-outline-secondary active" data-preview-width="1280" aria-pressed="true">Desktop</button>
              <button type="button" class="btn btn-outline-secondary" data-preview-width="390" aria-pressed="false">Phone</button>
            </div>
            <div class="btn-group btn-group-sm" role="group" aria-label="State of the product" data-preview-states hidden>
              <button type="button" class="btn btn-outline-secondary" data-preview-state="FOR_SALE" aria-pressed="false">For sale</button>
              <button type="button" class="btn btn-outline-secondary" data-preview-state="COMING_SOON" aria-pressed="false">Coming soon</button>
            </div>
            <button type="button" class="btn btn-outline-secondary btn-sm" data-preview-open>Open in a new tab</button>
            <a href="/admin/articles/blocks-help" target="_blank" rel="noopener">Help for blocks</a>
          </div>
          <div class="blocks-preview__status" role="status"></div>
          <ul class="blocks-preview__problems"></ul>
          <#-- Reason: without allow-scripts no script of the page can run in the administration. -->
          <div class="blocks-preview__frame"><iframe title="Preview of the page" sandbox="allow-same-origin"></iframe></div>
        </div>
    </div>
  </div>
  </div>

  <div class="form-horizontal admin-form">
  <div class="form-group row">
    <label for="${fields.editor.elementId}" class="col-form-label col-sm-2 label-fix">Editor</label>
    <div class="col-sm-3">
      <select name="${fields.editor.name}" id="${fields.editor.elementId}" class="form-control">
        <option value="markdown" <#if fields.editor.value == "markdown">selected</#if>>Markdown</option>
        <option value="blocks" <#if fields.editor.value == "blocks">selected</#if>>Markdown with blocks</option>
        <option value="html" <#if fields.editor.value == "html">selected</#if>>HTML</option>
      </select>
    </div>
  </div>
  <div class="form-group row">
    <#if canPublish!false>
      <label for="${fields.externalId.elementId}" class="col-form-label col-sm-2 label-fix">External ID</label>
      <div class="col-sm-3">
          <input type="text" name="${fields.externalId.name}" value="${fields.externalId.value!}" id="${fields.externalId.elementId}" class="form-control"/>
      </div>
    <#else>
      <input type="hidden" name="${fields.externalId.name}" value=""/>
    </#if>
  </div>
  <#if canPublish!false>
    <@forms.inputDateTime field=fields.validFrom label="Valid from" required=true inputDivClass="col-sm-3" />
    <@forms.inputDateTime field=fields.validTo label="Valid to" required=false inputDivClass="col-sm-3" />
  <#else>
    <input type="hidden" name="${fields.validFrom.name}" value="${fields.validFrom.value!}"/>
    <input type="hidden" name="${fields.validTo.name}" value="${fields.validTo.value!}"/>
    <div class="alert alert-info mt-3">
      This article will be saved as a <strong>draft</strong>. Only an administrator can publish it to the public website.
    </div>
  </#if>
  <div class="form-group row">
    <label for="${fields.keywords.elementId}" class="col-form-label col-sm-2 label-fix">Keywords</label>
    <div class="col-sm-3">
        <input type="text" name="${fields.keywords.name}" value="${fields.keywords.value!}" id="${fields.keywords.elementId}" class="form-control"/>
    </div>
  </div>
  <@forms.inputCheckbox field=fields.showOnBlog label="Show on blog" inputDivClass="col-sm-10" />
  <#if canPublish!false>
    <@forms.inputCheckbox field=fields.draft label="Draft (not public)" inputDivClass="col-sm-10" />
  <#else>
    <input type="hidden" name="${fields.draft.name}" value="true"/>
  </#if>
  <div class="form-group row">
    <label for="${fields.categories.elementId}" class="col-form-label col-sm-2 label-fix">Categories</label>
    <div class="col-sm-4">
        <select name="${fields.categories.name}" multiple size="5" id="${fields.categories.elementId}" class="form-control">
          <#list categories as category>
            <option value="${category.id}"<#if fields.categories.filledObjects?seq_contains(category.id)> selected</#if>>${category.title}</option>
          </#list>
        </select>
    </div>
  </div>
  <div class="form-group row">
    <label for="${fields.courseId.elementId}" class="col-form-label col-sm-2 label-fix">Course</label>
    <div class="col-sm-3">
      <select name="${fields.courseId.name}" id="${fields.courseId.elementId}" class="form-control">
        <option value="" <#if !fields.courseId.value?? || (fields.courseId.value!"") == "">selected</#if>></option>
        <#list courses as course>
          <option value="${course.id}" <#if (fields.courseId.value!"") == course.id>selected</#if>>${course.title}</option>
        </#list>
      </select>
    </div>
  </div>
  <div class="form-group row">
    <label for="${fields.moduleId.elementId}" class="col-form-label col-sm-2 label-fix">Module</label>
    <div class="col-sm-3">
      <select name="${fields.moduleId.name}" id="${fields.moduleId.elementId}" class="form-control">
        <option value="" <#if !fields.moduleId.value?? || (fields.moduleId.value!"") == "">selected</#if>></option>
        <#list modules as module>
          <option value="${module.id}" <#if (fields.moduleId.value!"") == module.id>selected</#if>>${module.title}</option>
        </#list>
      </select>
    </div>
  </div>
  </div>
  <div class="admin-form-actions d-flex flex-wrap gap-2">
    <#if fields.id.value?? && fields.id.value != "" && fields.id.value != "0">
      <a class="btn btn-outline-secondary" href="/admin/faqs?entityType=ARTICLE&entityId=${fields.id.value}">Edit FAQs</a>
    </#if>
    <button type="submit" class="btn btn-primary">Save and leave</button>
    <button type="submit" name="save" accesskey="s" class="btn btn-outline-secondary">Save</button>
  </div>
</form>

<#-- AI Agent for article editing -->
<#if (articleAgentAvailable!false) && (canPublish!false)>
<#include "/articles/agent/chat.ftl">
<div id="article-agent-icon" class="article-agent-icon" title="AI assistant for article editing">
    <i class="fas fa-robot"></i>
</div>
<script nonce="${_cspNonce}">
document.getElementById('article-agent-icon').addEventListener('click', function () { window.ArticleAgent.openChat(); });
</script>
</#if>

<script nonce="${_cspNonce}" src="/static/js/markdown-it.js?v190420"></script>
<link rel="stylesheet" type="text/css" href="/static/css/markdown-toolbar.css?v3" />
<script nonce="${_cspNonce}" src="/static/js/markdown-toolbar.js?v2"></script>
<script nonce="${_cspNonce}" src="/static/js/html-preview.js?v1"></script>
<script nonce="${_cspNonce}" src="/static/js/blocks-preview.js?v2"></script>
<#--
markdown-it-attrs is extension/plugin of markdown-it that allows custom styles using attributes such as {.text-box}
Extracted from NPM package markdown-it-attrs-3.0.3.tgz:
-->
<script nonce="${_cspNonce}" src="/static/js/markdown-it-attrs.browser-3.0.3.js?v190420"></script>
<script nonce="${_cspNonce}">
<!-- Document on ready implementation -->
function ready(callback) {
    // in case the document is already rendered
    if (document.readyState!='loading') callback();
    // modern browsers
    else if (document.addEventListener) document.addEventListener('DOMContentLoaded', callback);
    // IE <= 8
    else document.attachEvent('onreadystatechange', function(){
      if (document.readyState=='complete') callback();
    });
}

var md = null;
var blocksPreview = null;
var htmlPreview = null;
var editedContentElement = document.getElementById('markdown-content');
function updateResult(md) {
    if (md) {
        if (editedContentElement) {
            var editorSelect = document.getElementById("${fields.editor.elementId}");
            var isBlocks = editorSelect && editorSelect.value === "blocks";
            document.getElementById('html-preview').hidden = isBlocks;
            if (blocksPreview) {
                blocksPreview.update(isBlocks);
            }
            if (isBlocks) {
                return;
            }
            var html = "";
            if (editorSelect && editorSelect.value === "html") {
                html = editedContentElement.value;
            } else {
                html = md.render(editedContentElement.value);
            }
            if (htmlPreview) {
                htmlPreview.show(html);
            }
        }
    }
}

ready(function() {
    markdownItAttrs = window.markdownItAttrs;
    md = window.markdownit().use(markdownItAttrs);

    var toolbarElement = document.getElementById('markdown-toolbar');
    htmlPreview = window.HtmlPreview.init(document.getElementById('html-preview'));
    blocksPreview = window.BlocksPreview.init({
        container: document.getElementById('blocks-preview'),
        textarea: editedContentElement,
        slug: document.getElementById('article-slug'),
        title: document.getElementById('article-title'),
        showOnBlog: document.getElementById('${fields.showOnBlog.elementId}'),
        csrf: {name: "${_csrf.parameterName?js_string}", token: "${_csrf.token?js_string}"},
        onProductPage: function (isProductPage) {
            toolbarElement.classList.toggle('md-toolbar--product', isProductPage);
        }
    });
    updateResult(md);

    var editorSelectElement = document.getElementById("${fields.editor.elementId}");
    window.MarkdownToolbar.init(editedContentElement, toolbarElement, function () {
        oldVal = editedContentElement.value;
        updateResult(md);
    }, JSON.parse(toolbarElement.getAttribute('data-block-samples')));
    // Toolbar generates markdown syntax, so it is shown only for the Markdown editor
    function updateToolbarVisibility() {
        toolbarElement.style.display = editorSelectElement && editorSelectElement.value === "html" ? "none" : "";
        toolbarElement.classList.toggle('md-toolbar--blocks', !!editorSelectElement && editorSelectElement.value === "blocks");
    }
    if (editorSelectElement) {
        editorSelectElement.addEventListener('change', function () {
            updateToolbarVisibility();
            updateResult(md);
        }, false);
    }
    updateToolbarVisibility();
});

var historyLink = document.getElementById('article-history-link');
if (historyLink && editedContentElement) {
    historyLink.addEventListener('click', function (ev) {
        var inputs = Array.prototype.slice.call(editedContentElement.form.querySelectorAll('input[type="text"], textarea'));
        var changed = inputs.some(function (input) { return input.value !== input.defaultValue; });
        if (changed && !window.confirm('The article has changes that are not saved. Leave the editor without saving?')) {
            ev.preventDefault();
        }
    });
}

var oldVal = "";
function onMarkdownChange() {
    var currentVal = editedContentElement.value;
    if (currentVal == oldVal) {
      return; // check to prevent multiple simultaneous triggers
    }

    oldVal = currentVal;
    // action to be performed on textarea changed
    updateResult(md);
}

if (editedContentElement) {
    editedContentElement.addEventListener('change', onMarkdownChange, false);
    editedContentElement.addEventListener('keyup', onMarkdownChange, false);
    editedContentElement.addEventListener('input', onMarkdownChange, false);
    editedContentElement.addEventListener('paste', onMarkdownChange, false);
}

// DateTime format conversion between formio (d.M.yyyy HH:mm) and HTML5 (yyyy-MM-ddTHH:mm)
function convertFormioToDatetimeLocal(formioDate) {
    if (!formioDate) return '';
    // Parse "d.M.yyyy HH:mm" format (e.g., "1.1.2024 14:30")
    var parts = formioDate.match(/(\d+)\.(\d+)\.(\d+)\s+(\d+):(\d+)/);
    if (!parts) return '';

    var day = parts[1].padStart(2, '0');
    var month = parts[2].padStart(2, '0');
    var year = parts[3];
    var hour = parts[4].padStart(2, '0');
    var minute = parts[5].padStart(2, '0');

    return year + '-' + month + '-' + day + 'T' + hour + ':' + minute;
}

function convertDatetimeLocalToFormio(datetimeLocal) {
    if (!datetimeLocal) return '';
    // Parse "yyyy-MM-ddTHH:mm" format
    var parts = datetimeLocal.match(/(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/);
    if (!parts) return '';

    var year = parts[1];
    var month = parseInt(parts[2], 10); // Remove leading zero
    var day = parseInt(parts[3], 10);   // Remove leading zero
    var hour = parts[4];
    var minute = parts[5];

    return day + '.' + month + '.' + year + ' ' + hour + ':' + minute;
}

// Function to generate URL-friendly slug from text
function generateSlug(text) {
    if (!text) return '';

    // Mapping of Czech/Slovak characters to ASCII equivalents
    var charMap = {
        'á': 'a', 'Á': 'A', 'č': 'c', 'Č': 'C', 'ď': 'd', 'Ď': 'D',
        'é': 'e', 'É': 'E', 'ě': 'e', 'Ě': 'E', 'í': 'i', 'Í': 'I',
        'ň': 'n', 'Ň': 'N', 'ó': 'o', 'Ó': 'O', 'ř': 'r', 'Ř': 'R',
        'š': 's', 'Š': 'S', 'ť': 't', 'Ť': 'T', 'ú': 'u', 'Ú': 'U',
        'ů': 'u', 'Ů': 'U', 'ý': 'y', 'Ý': 'Y', 'ž': 'z', 'Ž': 'Z',
        'ä': 'a', 'Ä': 'A', 'ľ': 'l', 'Ľ': 'L', 'ĺ': 'l', 'Ĺ': 'L',
        'ô': 'o', 'Ô': 'O', 'ŕ': 'r', 'Ŕ': 'R'
    };

    var slug = text;

    // Replace Czech/Slovak characters with ASCII equivalents
    for (var char in charMap) {
        slug = slug.split(char).join(charMap[char]);
    }

    // Convert to lowercase
    slug = slug.toLowerCase();

    // Replace spaces and underscores with hyphens
    slug = slug.replace(/[\s_]+/g, '-');

    // Remove all non-alphanumeric characters except hyphens
    slug = slug.replace(/[^a-z0-9-]/g, '');

    // Replace multiple consecutive hyphens with single hyphen
    slug = slug.replace(/-+/g, '-');

    // Remove hyphens from start and end
    slug = slug.replace(/^-+|-+$/g, '');

    return slug;
}

// Initialize datetime inputs and checkboxes on page load
document.addEventListener('DOMContentLoaded', function() {
    // Auto-generate slug from title
    var titleInput = document.querySelector('input[name="${fields.title.name}"]');
    var slugInput = document.querySelector('input[name="${fields.slug.name}"]');

    if (titleInput && slugInput) {
        var isSlugManuallyEdited = false;

        // Track if user manually edited the slug
        slugInput.addEventListener('input', function() {
            if (this.value.trim() !== '') {
                isSlugManuallyEdited = true;
            } else {
                isSlugManuallyEdited = false;
            }
        });

        // Auto-generate slug when title changes (only if slug is empty or not manually edited)
        titleInput.addEventListener('input', function() {
            if (!isSlugManuallyEdited && slugInput.value.trim() === '') {
                slugInput.value = generateSlug(this.value);
            }
        });

        titleInput.addEventListener('blur', function() {
            if (!isSlugManuallyEdited && slugInput.value.trim() === '') {
                slugInput.value = generateSlug(this.value);
            }
        });
    }

    // Initialize datetime inputs
    var datetimeInputs = document.querySelectorAll('input[type="datetime-local"]');

    datetimeInputs.forEach(function(input) {
        var originalValue = input.getAttribute('data-original-value');
        if (originalValue) {
            input.value = convertFormioToDatetimeLocal(originalValue);
        }

        // Update hidden field when datetime changes
        input.addEventListener('change', function() {
            var hiddenField = document.getElementById(input.id + '_hidden');
            if (hiddenField) {
                hiddenField.value = convertDatetimeLocalToFormio(input.value);
            }
        });
    });

    // Before form submit, ensure all datetime values are converted
    var form = document.querySelector('.form-article-edit');
    if (form) {
        form.addEventListener('submit', function(e) {
            datetimeInputs.forEach(function(input) {
                var hiddenField = document.getElementById(input.id + '_hidden');
                if (hiddenField && input.value) {
                    hiddenField.value = convertDatetimeLocalToFormio(input.value);
                }
            });
        });
    }

    // Initialize checkbox switches with badge updates
    var checkboxSwitches = document.querySelectorAll('.form-check-input[type="checkbox"]');
    checkboxSwitches.forEach(function(checkbox) {
        checkbox.addEventListener('change', function() {
            var label = this.nextElementSibling;
            if (label && label.classList.contains('form-check-label')) {
                var badge = label.querySelector('.badge');
                if (badge) {
                    if (this.checked) {
                        badge.className = 'badge bg-success';
                        badge.textContent = 'Enabled';
                    } else {
                        badge.className = 'badge bg-secondary';
                        badge.textContent = 'Disabled';
                    }
                }
            }
        });
    });
});
</script>
</@layout.page>
