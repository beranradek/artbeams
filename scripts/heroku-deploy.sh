#!/bin/bash
# Pushes HEAD to the "heroku" git remote and waits for the release phase (DB migrations, see Procfile).
# Ends with an error when the release fails: in that case Heroku keeps the previous version running.
# When the same commit was already pushed and its release failed, only the release phase is run again.
# Needs: HEROKU_APP_NAME, HEROKU_API_KEY, git remote "heroku", heroku CLI, jq.
set -euo pipefail

POLL_SECONDS="${POLL_SECONDS:-5}"
MAX_POLLS="${MAX_POLLS:-120}"

latest_release() {
  heroku releases -a "$HEROKU_APP_NAME" -n 1 --json | jq -r ".[0].$1"
}

head_commit=$(git rev-parse HEAD)
deployed_commit=$(git ls-remote heroku refs/heads/main | cut -f1)
version_before=$(latest_release version)

if [ "$head_commit" != "$deployed_commit" ]; then
  git push heroku HEAD:main
elif [[ "$(latest_release description)" != *"Deploy ${head_commit:0:7}"* ]]; then
  # Reason: a retry repeats the latest release, which is not this commit (e.g. a config variable was changed later).
  echo "::error::Commit $head_commit was already pushed to Heroku and newer releases exist. Nothing deployed, push a new commit."
  exit 1
elif [ "$(latest_release status)" = "failed" ]; then
  echo "The last release of this commit failed, running the release phase again."
  heroku releases:retry -a "$HEROKU_APP_NAME"
else
  echo "Commit $head_commit is already released, nothing to deploy."
  exit 0
fi

# Reason: a failed release phase must fail the workflow, regardless of the exit code of git push.
for ((i = 0; i < MAX_POLLS; i++)); do
  version=$(latest_release version)
  status=$(latest_release status)
  if [ "$version" -gt "$version_before" ] && [ "$status" != "pending" ]; then
    if [ "$status" = "succeeded" ]; then
      echo "Release v$version succeeded."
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
