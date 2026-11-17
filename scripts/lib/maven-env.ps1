function Set-MavenRepoEnv {
    $repo = if ($env:MAVEN_REPO_LOCAL) { $env:MAVEN_REPO_LOCAL } else { "D:\maven\repo" }
    $repo = $repo.Replace('\', '/')
    $arg = "-Dmaven.repo.local=$repo"
    if (-not $env:MAVEN_ARGS) {
        $env:MAVEN_ARGS = $arg
    } elseif ($env:MAVEN_ARGS -notmatch [regex]::Escape($arg)) {
        $env:MAVEN_ARGS = "$($env:MAVEN_ARGS) $arg"
    }
}

function Get-MavenRepoArgs {
    $repo = if ($env:MAVEN_REPO_LOCAL) { $env:MAVEN_REPO_LOCAL } else { "D:\maven\repo" }
    $repo = $repo.Replace('\', '/')
    return @("-Dmaven.repo.local=$repo")
}