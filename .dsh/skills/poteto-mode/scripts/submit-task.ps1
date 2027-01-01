# Prepare one reviewed change. No remote or local writes unless -Apply is supplied.
[CmdletBinding()]
param(
    [Parameter(Mandatory)][string]$Worktree,
    [Parameter(Mandatory)][string]$Branch,
    [Parameter(Mandatory)][ValidatePattern('^[0-9a-f]{40}$')][string]$ExpectedHead,
    [Parameter(Mandatory)][string[]]$Files,
    [Parameter(Mandatory)][string]$Title,
    [Parameter(Mandatory)][string]$Why,
    [Parameter(Mandatory)][string]$Verification,
    [switch]$Apply
)
$ErrorActionPreference = 'Stop'
$repo = '303562915/unicanta'
function GitTask {
    $output = git --no-optional-locks --literal-pathspecs -c core.quotepath=false -C $Worktree @args
    if ($LASTEXITCODE) { throw "git $($args[0]) failed; inspect task worktree before resuming" }
    $output
}
function GitHubTask {
    $output = gh @args
    if ($LASTEXITCODE) { throw "gh $($args[0]) failed; check existing PR before resuming" }
    $output
}
function CheckTask {
    if ($Branch -in @('main','master','gh-pages','dev','HEAD') -or (GitTask branch --show-current) -cne $Branch) { throw 'Expected an isolated task branch' }
    if ((GitTask rev-parse HEAD) -cne $ExpectedHead) { throw 'Local HEAD changed' }
    if ((GitTask rev-parse --show-prefix)) { throw 'Use the task worktree root' }
    if ((GitTask rev-parse --absolute-git-dir) -eq (GitTask rev-parse --path-format=absolute --git-common-dir)) { throw 'Use a linked worktree' }
    $urls = @(GitTask remote get-url --all origin) + @(GitTask remote get-url --push --all origin)
    if ($urls.Count -ne 2 -or ($urls | Where-Object { $_ -notmatch '^(https://github\.com/|git@github\.com:|ssh://git@github\.com/)303562915/unicanta(\.git)?$' })) { throw 'Unexpected origin or push URL' }
    if (GitTask diff --cached --name-only) { throw 'Index is not empty; isolate staged work first' }
    $paths = @(GitTask diff --no-renames --name-only HEAD --) + @(GitTask ls-files --others --exclude-standard)
    if (!$paths.Count -or (Compare-Object -CaseSensitive $Files $paths)) { throw 'Pending files differ from the approved exact file list' }
    GitTask diff --check HEAD --
}
CheckTask
$plan = [ordered]@{branch=$Branch; head=$ExpectedHead; files=$Files; target="$repo`:master"; state='DRY_RUN'}
if (!$Apply) { return [pscustomobject]$plan }
# Never publish earlier unreviewed local commits or write to an unrelated existing branch.
$refs = @(GitTask ls-remote --heads origin refs/heads/master "refs/heads/$Branch")
$master = @($refs | Where-Object { $_.EndsWith("`trefs/heads/master") })
$task = @($refs | Where-Object { $_.EndsWith("`trefs/heads/$Branch") })
if ($master.Count -ne 1) { throw 'Missing master' }
$base = ($master[0] -split '\s+')[0]
$open = @(GitHubTask pr list -R $repo --state open --base master --head $Branch --json 'number,headRefOid,isDraft,isCrossRepository' | ConvertFrom-Json | ForEach-Object { $_ })
if (!$task.Count) {
    if ($open.Count -or $base -cne $ExpectedHead) { throw 'New branch must start at current master without an existing PR' }
} else {
    if ($task.Count -ne 1 -or ($task[0] -split '\s+')[0] -cne $ExpectedHead -or $open.Count -ne 1 -or $open[0].isDraft -or $open[0].isCrossRepository -or $open[0].headRefOid -cne $ExpectedHead) { throw 'Existing branch must match one ready same-repository PR' }
    GitTask merge-base --is-ancestor $base $ExpectedHead
}
CheckTask
GitTask add -- @Files | Out-Null
GitTask diff --cached --check
$staged = @(GitTask diff --cached --name-only --no-renames)
if (!$staged.Count -or (Compare-Object -CaseSensitive $Files $staged)) { throw 'Index changed; stop for inspection' }
GitTask commit -m $Title --only -- @Files | Out-Null
$sha = GitTask rev-parse HEAD
$changed = @(GitTask diff --no-renames --name-only $ExpectedHead $sha)
$parents = @(GitTask rev-parse "$sha^@")
if ($parents.Count -ne 1 -or $parents[0] -cne $ExpectedHead -or (GitTask branch --show-current) -cne $Branch -or !$changed.Count -or (Compare-Object -CaseSensitive $Files $changed) -or (GitTask status --porcelain)) { throw 'Post-commit state changed; not pushing' }
GitTask push -u origin "${sha}:refs/heads/$Branch" | Out-Null
if (!$open.Count) {
    $body = "## Why`n$Why`n`n## What changed`n$Title`n`n## Scope`n- $($Files -join "`n- ")`n`n## Verification`n$Verification`n`nCI and independent review pending for $sha."
    GitHubTask pr create -R $repo --base master --head $Branch --title $Title --body $body | Out-Null
}
$pr = GitHubTask pr view $Branch -R $repo --json 'state,url,headRefOid,baseRefName,isDraft,isCrossRepository' | ConvertFrom-Json
if ($pr.state -ne 'OPEN' -or $pr.isDraft -or $pr.isCrossRepository -or $pr.headRefOid -cne $sha -or $pr.baseRefName -cne 'master') { throw 'PR head not confirmed; inspect existing PR, do not duplicate' }
$plan.head = $sha
$plan.pr = $pr.url
$plan.state = 'AWAITING_CI_AND_REVIEW'
[pscustomobject]$plan
