param([string]$Capture='target')
$ErrorActionPreference='Stop'
$dir=New-Item -ItemType Directory ("target/run-"+[guid]::NewGuid().ToString('N').Substring(0,7))
function Invoke-Processor([string[]]$items){
 $out=& .\run.bat @items
 if($LASTEXITCODE){throw 'Processor failed'}
 $out
}
foreach($type in 'csv','parquet'){
 $f="$($dir.Name)/test.$type"
 $f="target/$f"
 Invoke-Processor @('generate',$f,'100003')
 $before=(Get-FileHash $f).Hash
 $one=Invoke-Processor @('query',$f,'4','8192')
 $two=Invoke-Processor @('query',$f,'2','8192')
 $ref=Invoke-Processor @('reference',$f,'2')
 if($one.Count -ne 4097 -or (Compare-Object $one $two -SyncWindow 0) -or (Compare-Object $one $ref -SyncWindow 0) -or (Get-FileHash $f).Hash -ne $before){throw 'reopen or reference mismatch'}
 Write-Output "$type 4096 groups exact match across fresh processes and SQL"
}
Invoke-Processor @('fixed',"target/$($dir.Name)/fixed.csv",'100003')
$fixed=Invoke-Processor @('query',"target/$($dir.Name)/fixed.csv",'2','8192')
if( (Compare-Object $one $fixed -SyncWindow 0) ){throw 'fixed mismatch'}
Write-Output '20-byte rows matched Parquet'
