# Read-only handoff check. Run in the task worktree, not the launcher worktree.
[CmdletBinding()]
param([string]$Worktree = '.', [long]$ReleaseRun = 0)
$ErrorActionPreference = 'Stop'
$repo = '303562915/unicanta'
function GitRead {
    $out = git --no-optional-locks -C $Worktree @args
    if ($LASTEXITCODE) { throw 'Git inspection failed' }
    $out
}
function Api([string]$path) {
    $out = gh api --method GET "repos/$repo/$path"
    if ($LASTEXITCODE -or !$out) { throw 'GitHub inspection failed' }
    ($out -join "`n") | ConvertFrom-Json -Depth 60 -NoEnumerate
}
function Result([string]$state, [string]$next) {
    $evidence.state = $state
    $evidence.next = $next
    [pscustomobject]$evidence | ConvertTo-Json -Compress
}
$evidence = [ordered]@{repo=$repo}
try {
    $branch = GitRead branch --show-current
    $head = GitRead rev-parse HEAD
    $evidence.branch = $branch
    $evidence.head = $head
    if (!$branch -or $branch -eq 'master') { return Result 'ISOLATE' '先进入独立任务分支' }
    $changes = @(GitRead status --porcelain=v1 --untracked-files=all)
    $evidence.pendingFiles = $changes.Count
    if ($changes.Count) { return Result 'UNCOMMITTED' '核对文件归属，在任务分支提交本次改动' }
    $origin = GitRead remote get-url origin
    if ($origin -notmatch '^(https://github\.com/|git@github\.com:|ssh://git@github\.com/)303562915/unicanta(\.git)?$') {
        return Result 'WRONG_REPO' '核对 origin；不得向其他仓库发送分支名'
    }
    $ownerBranch = [uri]::EscapeDataString("303562915:$branch")
    $prs = Api "pulls?state=all&base=master&head=$ownerBranch&per_page=100"
    $matchesHead = @($prs | Where-Object { $_.head.sha -ceq $head -and $_.head.ref -ceq $branch -and $_.head.repo.full_name -eq $repo -and $_.base.ref -ceq 'master' })
    if (!$matchesHead.Count) {
        $remote = GitRead ls-remote --heads origin "refs/heads/$branch"
        if (!$remote) { return Result 'NO_REMOTE_BRANCH' '确认本任务有独立提交后推送同名分支' }
        if (($remote -split '\s+')[0] -cne $head) { return Result 'HEAD_MISMATCH' '核对分支分歧，禁止强推' }
        return Result 'NO_PR' '创建或核对指向 master 的本任务 PR'
    }
    if ($matchesHead.Count -ne 1) { return Result 'AMBIGUOUS' '同一提交有多个 PR，先核对任务归属' }
    $pr = $matchesHead[0]
    $evidence.pr = $pr.number
    if ($pr.state -eq 'open') {
        if ($pr.draft) { return Result 'DRAFT' '检查是否可转为 ready PR' }
        return Result 'OPEN' '按 merge-controller 核实基线、当前 SHA 构建、独立审核、Guard 及实际合并'
    }
    if (!$pr.merged_at -or !$pr.merge_commit_sha) { return Result 'CLOSED' 'PR 关闭但未合并' }
    $merge = $pr.merge_commit_sha
    $evidence.merge = $merge
    if (!$ReleaseRun) {
        $runs = Api "actions/workflows/development-release.yml/runs?event=push&branch=master&head_sha=$merge&per_page=1"
        if (!$runs.workflow_runs.Count) { return Result 'NO_RELEASE_RUN' '查主线发布运行，核对是否应触发' }
        $ReleaseRun = $runs.workflow_runs[0].id
    }
    $run = Api "actions/runs/$ReleaseRun"
    $evidence.releaseRun = $run.id
    if ($run.path -cne '.github/workflows/development-release.yml' -or $run.head_branch -cne 'master' -or $run.event -ne 'push' -or !$run.head_sha) {
        return Result 'WRONG_RUN' '仅接受 master 的开发版 push 运行'
    }
    if ($run.head_sha -cne $merge) {
        $diff = Api "compare/$merge...$($run.head_sha)?per_page=1"
        if ($diff.status -ne 'ahead' -or $diff.merge_base_commit.sha -cne $merge) { return Result 'WRONG_SHA' '发布提交未包含本次合并' }
    }
    if ($run.conclusion -ne 'success') { return Result 'RELEASE_PENDING_OR_FAILED' '按 run ID 核对运行状态及失败步骤' }
    $jobs = Api "actions/runs/$ReleaseRun/attempts/$($run.run_attempt)/jobs"
    $published = @($jobs.jobs | Where-Object { $_.conclusion -eq 'success' } | ForEach-Object { $_.steps } | Where-Object { $_.name -ceq 'Publish rolling prerelease' -and $_.conclusion -eq 'success' })
    if (!$published.Count) { return Result 'NOT_PUBLISHED' '检查后继版本，用 -ReleaseRun 指定实际发布的运行' }
    $evidence.build = $run.run_number
    Result 'PUBLISH_STEP_VERIFIED' '仅证明发布步骤，另核对交付记录、APK 及功能验收'
} catch {
    Result 'UNKNOWN' '读取失败，保留未完成状态，检查 Git 和 GitHub 访问'
    exit 1
}
