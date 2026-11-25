. "$PSScriptRoot/common.ps1"
$groups = [ordered]@{
    'Java implementation' = @(Get-ChildItem "$projectRoot/code/server/src/main/java" -Recurse -File -Filter *.java)
    'React TypeScript' = @(Get-ChildItem "$projectRoot/code/desktop/src" -Recurse -File | Where-Object Extension -In '.ts','.tsx')
    'Electron' = @(Get-ChildItem "$projectRoot/code/desktop/electron" -File -Filter *.cjs)
    'Styles (separate)' = @(Get-ChildItem "$projectRoot/code/desktop/src" -File -Filter *.css)
    'Tests (separate)' = @(Get-ChildItem "$projectRoot/code/server/src/test" -Recurse -File -Filter *.java)
    'SQL (separate)' = @(Get-ChildItem "$projectRoot/code/server/src/main/resources" -Recurse -File -Filter *.sql)
    'Scripts (separate)' = @(Get-ChildItem $PSScriptRoot -File -Filter *.ps1)
}
foreach ($group in $groups.GetEnumerator()) {
    $lines = @($group.Value | ForEach-Object { Get-Content -LiteralPath $_.FullName })
    [PSCustomObject]@{
        Category = $group.Key
        Files = $group.Value.Count
        PhysicalLines = $lines.Count
        NonblankLines = @($lines | Where-Object { $_.Trim().Length -gt 0 }).Count
    }
}
