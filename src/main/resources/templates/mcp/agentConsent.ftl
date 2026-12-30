<!DOCTYPE html>
<html lang="en">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="robots" content="noindex, nofollow" />
    <title>Allow access - ${xlat['website.name']!''}</title>
    <link href="/static/css/bootstrap.min.css" type="text/css" rel="stylesheet">
    <style nonce="${_cspNonce}">
      body { background: #f3f5f7; }
      .consent { max-width: 560px; margin: 6vh auto 2rem; background: #fff; border: 1px solid #d9dee3; border-radius: 10px; padding: 2rem; }
      .consent h1 { font-size: 1.5rem; margin-bottom: 1rem; overflow-wrap: anywhere; }
      .consent dl { display: grid; grid-template-columns: max-content 1fr; gap: .35rem 1rem; margin-bottom: 1rem; }
      .consent dt { font-weight: 400; color: #56616b; }
      .consent dd { margin: 0; font-weight: 600; overflow-wrap: anywhere; }
      .consent fieldset { margin: 1.25rem 0; }
      .consent legend { font-size: 1rem; font-weight: 600; margin-bottom: .5rem; }
      .consent .form-check { margin-bottom: .35rem; }
      .consent .actions { display: flex; gap: .75rem; }
      @media (max-width: 600px) { .consent { margin: 0; border: 0; border-radius: 0; min-height: 100vh; padding: 1.25rem; } }
    </style>
  </head>
  <body>
    <main class="consent">
      <h1>Allow "${clientName}" to work in your name?</h1>
      <dl>
        <dt>You are logged in as</dt><dd><#if _loggedUser??>${_loggedUser.login}</#if></dd>
        <dt>Website</dt><dd>${xlat['website.name']!''}</dd>
        <dt>Application returns to</dt><dd>${redirectHost}<#if localApplication> (this computer)</#if></dd>
      </dl>
      <div class="alert alert-warning">
        <strong>Continue only when you have just started this connection yourself.</strong>
        The application chose its name itself, nobody verified it.
        <#if localApplication>It runs on your computer. Any program on your computer can use this name.</#if>
      </div>
      <#if scopes?has_content>
      <form action="/oauth2/authorize" method="post">
        <input type="hidden" name="client_id" value="${clientId}">
        <input type="hidden" name="state" value="${state}">
        <fieldset>
          <legend>The application can:</legend>
          <#list scopes as scope>
          <div class="form-check">
            <input class="form-check-input" type="checkbox" name="scope" value="${scope.value}" id="scope-${scope?index}" checked>
            <label class="form-check-label" for="scope-${scope?index}">${scope.description}</label>
          </div>
          </#list>
        </fieldset>
        <p class="text-muted small">It never can do more than you. It cannot publish a draft of an article.
          Other saved changes, also of public articles, are public at once. All changes are recorded.
          You can end the access in the administration: your login at the top - Connected AI agents.</p>
        <div class="actions">
          <button type="submit" class="btn btn-primary">Allow</button>
          <button type="submit" class="btn btn-outline-secondary" form="deny">Do not allow</button>
        </div>
      </form>
      <form id="deny" action="/oauth2/authorize" method="post">
        <input type="hidden" name="client_id" value="${clientId}">
        <input type="hidden" name="state" value="${state}">
      </form>
      <#else>
      <p>Your account has no permission for what the application asks for.</p>
      </#if>
    </main>
  </body>
</html>
