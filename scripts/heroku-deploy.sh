#!/bin/bash
# Pushes HEAD to the "heroku" git remote and waits for the release phase (DB migrations, see Procfile).
# Ends with an error when the release fails: in that case Heroku keeps the previous version running.
# When the same commit was already pushed and its release failed, only the release phase is run again (without a new build).
# After a successful release it waits until the public website is healthy (HEALTH_CHECK_URL), otherwise it also ends with an error.
# Needs: HEROKU_APP_NAME, HEROKU_API_KEY, HEALTH_CHECK_URL, git remote "heroku", heroku CLI, jq, curl.
set -euo pipefail

POLL_SECONDS="${POLL_SECONDS:-5}"
MAX_POLLS="${MAX_POLLS:-120}"
MAX_HEALTH_POLLS="${MAX_HEALTH_POLLS:-60}"
: "${HEALTH_CHECK_URL:?Missing URL of the health check, e.g. https://www.example.com/health}"

# All releases, the newest first. JSON of Heroku Platform API: version, status, description, current, slug.id
releases() {
  heroku releases -a "$HEROKU_APP_NAME" -n 200 --json | jq 'sort_by(-.version)'
}

latest_release() {
  releases | jq -r ".[0].$1"
}

# The response is not printed, it contains the e-mail of the user and the log of GitHub Actions is public.
# Creates a new release from an already built slug, which starts its release phase again.
# Reason: "heroku releases:retry" repeats the latest release, which can be another one (e.g. a config variable was changed).
release_slug() {
  curl --fail --silent --show-error -o /dev/null -X POST "https://api.heroku.com/apps/$HEROKU_APP_NAME/releases" \
    -H @<(echo "Authorization: Bearer $HEROKU_API_KEY") \
    -H "Accept: application/vnd.heroku+json; version=3" -H "Content-Type: application/json" \
    -d "{\"slug\": \"$1\", \"description\": \"Retry: Deploy ${head_commit:0:8}\"}"
}

# Waits until the website answers 200 with the deployed commit.
# Reason: the previous version can still answer for a while after the release, its answer must not count.
wait_until_healthy() {
  local response status commit
  for ((i = 0; i < MAX_HEALTH_POLLS; i++)); do
    # The last line is the HTTP status, 000 when there is no connection.
    response=$(curl --silent --max-time 10 -w '\n%{http_code}' "$HEALTH_CHECK_URL" || true)
    status="${response##*$'\n'}"
    commit=$(jq -r '.commit // empty' <<< "${response%$'\n'*}" 2> /dev/null || true)
    if [ "$status" = "200" ] && [ "$commit" = "$head_commit" ]; then
      echo "Website is healthy and runs commit $head_commit."
      return 0
    fi
    if [ "$status" = "200" ] && [ -z "$commit" ]; then
      echo "::warning::Website is healthy, but it does not show its commit (was SOURCE_VERSION set during the build?)."
      return 0
    fi
    sleep "$POLL_SECONDS"
  done
  echo "::error::Release succeeded, but $HEALTH_CHECK_URL is not healthy with commit $head_commit" \
    "(last status: $status, commit: ${commit:-unknown}). Check: heroku logs -a <app-name>. Previous version: heroku rollback -a <app-name>"
  return 1
}

head_commit=$(git rev-parse HEAD)
deployed_commit=$(git ls-remote heroku refs/heads/main | cut -f1)
releases_before=$(releases)
version_before=$(jq -r '.[0].version' <<< "$releases_before")

if [ "$head_commit" != "$deployed_commit" ]; then
  git push heroku HEAD:main
else
  commit_slug=$(jq -r --arg text "Deploy ${head_commit:0:7}" \
    '[.[] | select((.description | contains($text)) and .slug.id != null)][0].slug.id // empty' <<< "$releases_before")
  current_slug=$(jq -r '[.[] | select(.current)][0].slug.id // empty' <<< "$releases_before")
  if [ -z "$commit_slug" ]; then
    echo "::error::Commit $head_commit was already pushed to Heroku, but its release was not found. Nothing deployed." \
      "Push a new commit: git commit --allow-empty -m 'Deploy again [deploy]'"
    exit 1
  elif [ "$commit_slug" = "$current_slug" ]; then
    echo "Commit $head_commit is already released, nothing to deploy."
    wait_until_healthy
    exit 0
  fi
  echo "Commit $head_commit was already built, but it is not running. Starting its release phase again."
  release_slug "$commit_slug"
fi

# Reason: a failed release phase must fail the workflow, regardless of the exit code of git push.
for ((i = 0; i < MAX_POLLS; i++)); do
  version=$(latest_release version)
  status=$(latest_release status)
  if [ "$version" -gt "$version_before" ] && [ "$status" != "pending" ]; then
    if [ "$status" = "succeeded" ]; then
      echo "Release v$version succeeded."
      wait_until_healthy
      exit 0
    fi
    echo "::error::Release v$version: $status. DB migration or start of the release failed, the previous version keeps running."
    heroku releases:output "v$version" -a "$HEROKU_APP_NAME" || true
    exit 1
  fi
  sleep "$POLL_SECONDS"
done
echo "::error::Release did not finish in time, check: heroku releases -a <app-name>"
exit 1
