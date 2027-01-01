<#
.SYNOPSIS
Mostra o DocGen num projeto de exemplo, passo a passo, sem usar nada seu.

.DESCRIPTION
Copia o projeto de exemplo para uma pasta temporária e usa ali uma pasta de dados só da demonstração.
Os seus projetos, a sua pasta de dados e o Ollama ficam de fora, e nenhum modelo de IA é usado. No fim,
confere que o DocGen não mudou nenhum arquivo do projeto e apaga a pasta temporária.

.PARAMETER InstallDir
A pasta do DocGen, se não for a que o instalador registrou.

.PARAMETER NoPause
Não espera um Enter entre os passos.

.PARAMETER Keep
Guarda a pasta temporária no fim, para você continuar explorando.

.EXAMPLE
.\Start-DocGenDemo.ps1
#>
[CmdletBinding()]
param([string] $InstallDir, [switch] $NoPause, [switch] $Keep)

. (Join-Path $PSScriptRoot 'DocGen.Common.ps1')

$docgen = Find-DocGen -InstallDir $InstallDir

# In the kit the example is in examples; in the repository, beside this folder.
$kit = Split-Path -Parent $PSScriptRoot
$example = @('examples', '.') |
    ForEach-Object { [IO.Path]::Combine($kit, $_, 'sample-project') } |
    Where-Object { Test-Path -LiteralPath $_ -PathType Container } |
    Select-Object -First 1
if (-not $example) {
    Stop-WithMessage "Falta a pasta examples\sample-project do kit. Extraia o kit inteiro de novo."
}

$name = 'DocGen-demo-' + [guid]::NewGuid().ToString('N').Substring(0, 8)
$work = [IO.Path]::Combine([IO.Path]::GetTempPath(), $name)
$data = [IO.Path]::Combine($work, 'dados')
$project = [IO.Path]::Combine($work, 'horta')
$script:step = 0

function Show-Step {
    param([Parameter(Mandatory)] [string] $Title, [Parameter(Mandatory)] [string] $Text)
    if ($script:step -gt 0 -and -not $NoPause) {
        [void] (Read-Host "`nEnter para o próximo passo")
    }
    $script:step++
    Write-Host ''
    Write-Host "$($script:step). $Title" -ForegroundColor Cyan
    Write-Host $Text
}

# Shows the command as it is typed, runs it and stops the demonstration if it fails.
function Invoke-Step {
    param([Parameter(Mandatory)] [string[]] $Arguments)
    $typed = ($Arguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    Write-Host ''
    Write-Host "> docgen $typed" -ForegroundColor Yellow
    Invoke-DocGen -DocGen $docgen -DataDir $data -Arguments $Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "docgen $typed terminou com o código $LASTEXITCODE"
    }
}

# The name and the SHA-256 of every file, to compare before and after.
function Get-ProjectFiles {
    foreach ($file in Get-ChildItem -LiteralPath $project -Recurse -File -Force | Sort-Object FullName) {
        $file.FullName.Substring($project.Length) + ' ' + (Get-FileHash -LiteralPath $file.FullName).Hash
    }
}

$failure = $null
try {
    Show-Step 'Uma cópia temporária do projeto' @"
O exemplo é a rega de uma horta comunitária, com dados inventados: três módulos em Python, testes,
documentação e um defeito de propósito. A cópia fica em:
  $project
"@
    [void] (New-Item -ItemType Directory -Path $data -Force)
    Copy-Item -LiteralPath $example -Destination $project -Recurse
    # What DocGen has to leave out: a file with a secret, and what .gitignore names.
    [void] (New-Item -ItemType Directory -Path ([IO.Path]::Combine($project, 'build')))
    [IO.File]::WriteAllText([IO.Path]::Combine($project, 'build', 'saida.log'), "arquivo gerado`n")
    [IO.File]::WriteAllText([IO.Path]::Combine($project, '.env'), "HORTA_API_TOKEN=valor-ficticio`n")
    $before = @(Get-ProjectFiles)

    Show-Step 'Registrar o projeto' @"
O DocGen passa a conhecer a pasta. Ele só lê: escrever nela exige outra permissão.
"@
    Invoke-Step 'project', 'add', $project

    Show-Step 'Consultar o projeto' @"
O projeto numa tela: linguagens, módulos, documentação e o que o DocGen pode fazer nele.
"@
    Invoke-Step 'project', 'summary', 'horta'

    Show-Step 'Inspecionar os arquivos' @"
O que o DocGen pode ler e o que fica de fora: o .env, por ser um arquivo sensível, e a pasta build.
"@
    Invoke-Step 'project', 'inspect', 'horta'

    Show-Step 'Ver a arquitetura' 'Os módulos e quem depende de quem, tirados dos manifestos do projeto, sem usar IA.'
    Invoke-Step 'architecture', 'horta'

    Show-Step 'Pesquisar no código' 'A busca acha a regra pelo assunto. É por palavras, sem usar IA.'
    Invoke-Step 'project', 'search', 'chuva', 'rega', 'RF-03', '--project=horta', '--limit=2'

    Show-Step 'Registrar uma memória' 'Uma decisão do projeto que você quer que o DocGen lembre.'
    Invoke-Step 'memory', 'add', '--project=horta', '--category=DECISION',
        '--title=Chuva substitui a rega', '--body=A partir de 5 mm de chuva no dia, nenhum canteiro é regado (RF-03).'

    Show-Step 'Consultar a memória' 'A mesma decisão, achada por uma palavra dela.'
    Invoke-Step 'memory', 'search', 'chuva', '--project=horta'

    Show-Step 'Ver os agentes' @"
Os agentes que fazem os planos e as alterações. Aqui nenhum trabalhou ainda: todos dependem de um
modelo de IA.
"@
    Invoke-Step 'agent', 'list'

    Show-Step 'Consultar as tarefas' 'Cada pedido a um agente vira uma tarefa, com histórico. Ainda não há nenhuma.'
    Invoke-Step 'task', 'list'

    # The first request of the example, which its document quotes.
    $request = @()
    foreach ($line in [IO.File]::ReadAllLines([IO.Path]::Combine($project, 'docs', 'pedidos.md'))) {
        if ($line.StartsWith('> ')) {
            $request += '  ' + $line.Substring(2)
        } elseif ($request) {
            break
        }
    }
    Show-Step 'Preparar um pedido de plano' @"
O arquivo docs\pedidos.md do exemplo traz pedidos prontos. Este corrige o defeito de propósito:

$($request -join "`n")

O comando seria docgen plan "<o pedido>" --project=horta. A demonstração não o executa, porque ele
precisa de um modelo de IA.
"@

    Show-Step 'O que falta para usar IA' @"
1. Instale o Ollama (https://ollama.com) e baixe um modelo por ele ou pelo aplicativo do DocGen.
   O DocGen não baixa modelos sozinho.
2. Rode docgen doctor: ele diz se o Ollama responde, os modelos que você tem e quais cabem na máquina.
3. Peça um plano. Ele só lê o projeto, e nada é escrito sem a sua aprovação.
A qualidade das respostas com modelos reais ainda não foi medida.
"@

    $after = @(Get-ProjectFiles)
    Write-Host ''
    if (Compare-Object -ReferenceObject $before -DifferenceObject $after) {
        throw 'algum arquivo do projeto de exemplo mudou durante a demonstração, e nenhum passo deveria mudá-los'
    }
    Write-Host "Nenhum dos $($before.Count) arquivos do projeto mudou." -ForegroundColor Green
} catch {
    $failure = $_.Exception.Message
}

if ($Keep) {
    Write-Host ''
    Write-Host "Guardei tudo em $work. Para continuar com esses dados:"
    Write-Host "  .\Open-DocGenTerminal.ps1 -DataDir `"$data`" -Folder `"$project`""
} elseif (Test-Path -LiteralPath $work) {
    Remove-Item -LiteralPath $work -Recurse -Force -ErrorAction SilentlyContinue
    if (Test-Path -LiteralPath $work) {
        Write-Host "Não consegui apagar a pasta temporária: $work"
    } else {
        Write-Host 'Apaguei a pasta temporária da demonstração.'
    }
}
if ($failure) {
    Stop-WithMessage "A demonstração parou: $failure."
}
