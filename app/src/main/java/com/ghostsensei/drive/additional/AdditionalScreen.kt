package com.ghostsensei.drive.additional

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.ghostsensei.drive.Graph
import com.ghostsensei.drive.data.Accounts
import com.ghostsensei.drive.data.ItemEntity
import kotlinx.coroutines.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdditionalScreen(onBack:()->Unit) {
    val context=LocalContext.current
    val repo=remember {Graph.repo};val account=remember {Accounts.activeId(context)}
    fun valid(){check(Graph.repo===repo && Accounts.activeId(context)==account){"Account changed. Reopen Additional in the original account."}}
    val scope=rememberCoroutineScope()
    var tool by remember {mutableIntStateOf(0)}
    var files by remember {mutableStateOf<List<File>>(emptyList())}
    var outputs by remember {mutableStateOf<List<File>>(emptyList())}
    var pendingDeviceExport by remember {mutableStateOf<List<File>>(emptyList())}
    var password by remember {mutableStateOf("")}
    var dpi by remember {mutableIntStateOf(144)}
    var busy by remember {mutableStateOf(false)}
    var status by remember {mutableStateOf("")}
    var job by remember {mutableStateOf<Job?>(null)}
    var showHelp by remember {mutableStateOf(false)}
    var showLicenses by remember {mutableStateOf(false)}
    var showDrive by remember {mutableStateOf(false)}
    var showDestination by remember {mutableStateOf(false)}
    fun start(validateInitially:Boolean=true,work:suspend CoroutineScope.()->Unit){
        if(busy)return
        busy=true;status="Working locally..."
        job=scope.launch {try{if(validateInitially)valid();work()}catch(e:CancellationException){status="Canceled. Originals unchanged."}catch(t:Exception){status=t.message ?: "Could not finish"}finally{busy=false}}
    }
    suspend fun copyChecked(input:java.io.InputStream,out:java.io.OutputStream){
        val state=currentCoroutineContext()
        DocumentCopy.transfer(input,out,{state.ensureActive();valid()})
    }
    fun label(f:File)=f.name.replace(Regex("^[0-9a-f-]{36}-"),"")
    fun importUris(uris:List<Uri>)=start {
        val imported=withContext(Dispatchers.IO){val staged=mutableListOf<File>();try {uris.map {uri->
            ensureActive();val originalName=runCatching{context.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{cursor->if(cursor.moveToFirst())cursor.getString(0) else null}}.getOrNull().orEmpty().replace(Regex("[^a-zA-Z0-9._ -]"),"_").takeLast(80).ifBlank{"selected-file"}
            val f=File(File(context.cacheDir,"additional-inputs").apply{mkdirs()},"${java.util.UUID.randomUUID()}-$originalName")
            try{context.contentResolver.openInputStream(uri)?.use{input->f.outputStream().use{out->val state=currentCoroutineContext();DocumentCopy.transfer(input,out,{state.ensureActive();valid()},{check(f.parentFile!!.usableSpace>32L*1024*1024){"Not enough free space for a local copy"}})}} ?: error("Cannot open selected file");staged+=f;f}catch(t:Throwable){f.delete();throw t}
        }}catch(t:Throwable){staged.forEach{it.delete()};throw t}}
        try{valid()}catch(t:Throwable){imported.forEach{it.delete()};throw t};files=if(tool==0)files+imported else imported.take(1);outputs=emptyList();status="${files.size} selected. Images use the order shown below."
    }
    val gallery=rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()){uris->if(uris.isNotEmpty())importUris(uris)}
    val pdfPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->if(uri!=null)importUris(listOf(uri))}
    val savePdf=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")){uri->if(uri!=null)start(validateInitially=false){
        try {valid();val source=pendingDeviceExport.single();withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri,"w")?.use{out->source.inputStream().use{copyChecked(it,out)}} ?: error("Cannot write destination")};status="Saved new PDF to your chosen destination. Originals unchanged."}
        catch(t:Throwable){val removed=withContext(NonCancellable+Dispatchers.IO){runCatching{android.provider.DocumentsContract.deleteDocument(context.contentResolver,uri)}.getOrDefault(false)};if(!removed)throw java.io.IOException("Export did not finish. The new destination file could not be removed; remove the incomplete copy from your selected location.",t);throw t}
    }}
    val saveImages=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->if(uri!=null)start{
        val created=mutableListOf<Uri>()
        try {val count=withContext(Dispatchers.IO){pendingDeviceExport.forEachIndexed {i,f->
            ensureActive();val parent=android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,android.provider.DocumentsContract.getTreeDocumentId(uri))
            val dest=android.provider.DocumentsContract.createDocument(context.contentResolver,parent,"image/png","page-${i+1}-${System.currentTimeMillis()}.png") ?: error("Cannot create page ${i+1}")
            created+=dest
            context.contentResolver.openOutputStream(dest,"w")?.use{out->f.inputStream().use{copyChecked(it,out)}} ?: error("Cannot write page ${i+1}")
        };pendingDeviceExport.size};status="Saved $count PNG pages to your chosen folder."}
        catch(t:Throwable){var failed=0;withContext(NonCancellable+Dispatchers.IO){created.forEach{dest->if(!runCatching{android.provider.DocumentsContract.deleteDocument(context.contentResolver,dest)}.getOrDefault(false))failed++}};if(failed>0)throw java.io.IOException("Export did not finish. $failed new page files could not be removed from the selected folder.",t);throw t}
    }}
    BackHandler {if(busy)job?.cancel() else onBack()}
    Scaffold(topBar={TopAppBar(title={Text("Additional")},navigationIcon={TextButton(onClick={if(busy)job?.cancel() else onBack()}){Text(if(busy)"Cancel" else "Back")}})}){padding->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text("Document tools",style=MaterialTheme.typography.headlineSmall);TextButton(onClick={showHelp=true}){Text("Info")}}
            Text("Offline tools. Originals unchanged.")
            listOf("Images to PDF","PDF to images","Lock PDF").forEachIndexed {i,label->
                FilterChip(selected=tool==i,enabled=!busy,onClick={tool=i;files=emptyList();outputs=emptyList();password="";status=""},label={Text(label)})
            }
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Button(enabled=!busy,onClick={if(tool==0)gallery.launch(arrayOf("image/*")) else pdfPicker.launch(arrayOf("application/pdf"))}){Text(if(tool==0)"Choose images" else "Choose PDF")}
                OutlinedButton(enabled=!busy,onClick={showDrive=true}){Text("From Drive")}
            }
            files.forEachIndexed{i,f->
                Column(Modifier.fillMaxWidth()){
                    Text("${i+1}. ${label(f)}")
                    Row {
                        if(tool==0){
                            TextButton(enabled=!busy && i>0,onClick={files=files.toMutableList().apply{add(i-1,removeAt(i))};outputs=emptyList()}){Text("Move up")}
                            TextButton(enabled=!busy && i<files.lastIndex,onClick={files=files.toMutableList().apply{add(i+1,removeAt(i))};outputs=emptyList()}){Text("Move down")}
                        }
                        TextButton(enabled=!busy,onClick={files=files.filterIndexed{index,_->index!=i};outputs=emptyList()}){Text("Remove")}
                    }
                }
            }
            if(tool==1){Text("PNG resolution");Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf(72,144,300).forEach{value->FilterChip(selected=dpi==value,enabled=!busy,onClick={dpi=value;outputs=emptyList()},label={Text("$value DPI")})}}}
            if(tool==2){OutlinedTextField(value=password,onValueChange={password=it;outputs=emptyList()},label={Text("Password for the new PDF")},visualTransformation=PasswordVisualTransformation(),enabled=!busy,singleLine=true);Text("AES-256. Password cannot be recovered.")}
            Button(enabled=!busy && files.isNotEmpty() && (tool!=2 || password.isNotEmpty()),onClick={start {
                val selected=files.toList();val selectedTool=tool;val selectedDpi=dpi;val pw=password
                outputs=withContext(Dispatchers.IO){DocumentTools.init(context);val coroutine=currentCoroutineContext();val active={coroutine.ensureActive();valid()};val outDir=File(context.cacheDir,"additional-results")
                    when(selectedTool){0->listOf(DocumentTools.imagesToPdf(selected,outDir,active));1->DocumentTools.pdfToPng(selected.single(),outDir,selectedDpi,checkActive=active);else->listOf(DocumentTools.lockPdf(selected.single(),outDir,pw,active))}}
                password="";status="Created ${outputs.size} new file(s). Choose where to save below. Nothing uploaded."
            }}){Text(if(busy)"Working..." else "Create new copy")}
            if(busy){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton(onClick={job?.cancel()}){Text("Cancel")}}
            if(outputs.isNotEmpty() && !busy){Button(onClick={pendingDeviceExport=outputs.toList();if(tool==1)saveImages.launch(null) else savePdf.launch(if(tool==2)"Locked.pdf" else "Images.pdf")}){Text("Save to device")};OutlinedButton(onClick={showDestination=true}){Text("Save to Drive...")}}
            if(status.isNotBlank())Text(status)
        }
    }
    if(showHelp)AlertDialog(onDismissRequest={showHelp=false},title={Text("Document tools")},text={Column(Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Text("Works locally. No ads, AI model download or automatic upload. Choose Save after creating a copy.")
        Text("Images to PDF: JPEG bytes are embedded without recompression. Other images use lossless encoding. Pages follow the order shown; no automatic downscaling. Camera orientation is applied during PDF placement without changing the original image pixels.")
        Text("PDF to images: each page becomes a lossless PNG. Text and vectors are rasterized at your chosen DPI. Choose a lower DPI explicitly if a page exceeds available memory.")
        Text("Lock PDF: a new AES-256 password-protected copy. Keep your password somewhere safe. Ghost does not save it or recover it.")
        TextButton(onClick={showHelp=false;showLicenses=true}){Text("Open-source licenses")}
    }},confirmButton={TextButton(onClick={showHelp=false}){Text("Done")}})
    if(showLicenses)AlertDialog(onDismissRequest={showLicenses=false},title={Text("Document tool licenses")},text={val text=remember{listOf("pdfbox-android-LICENSE.txt","pdfbox-android-NOTICE.txt","bouncycastle-LICENSE.txt").joinToString("\n\n"){name->runCatching{context.assets.open("licenses/$name").bufferedReader().use{it.readText()}}.getOrDefault(name)}};Text(text,Modifier.heightIn(max=420.dp).verticalScroll(rememberScrollState()))},confirmButton={TextButton(onClick={showLicenses=false}){Text("Done")}})
    if(showDestination)com.ghostsensei.drive.ui.FolderPickerDialog("Save new document copies","Save here",null,{showDestination=false},{folder->showDestination=false;start{valid();val uris=outputs.map{FileProvider.getUriForFile(context,context.packageName+".files",it)};repo.enqueueUploads(uris,folder,persist=false,expectedExternalAccount=account);status="Queued ${uris.size} new file(s) to the chosen Drive folder."}},destinationRepository=repo)
    if(showDrive)AdditionalDrivePicker(tool==0,repo,{showDrive=false}){item->showDrive=false;start{
        val local=withContext(Dispatchers.IO){repo.useLocalDownload(item,onProgress={_,_->}){src->val f=File(File(context.cacheDir,"additional-inputs").apply{mkdirs()},"${java.util.UUID.randomUUID()}-${item.name.replace(Regex("[^a-zA-Z0-9._ -]"),"_").takeLast(80)}");try{require(f.parentFile!!.usableSpace>src.length()+32L*1024*1024){"Not enough free space for a local copy"};src.inputStream().use{input->f.outputStream().use{copyChecked(input,it)}};f}catch(t:Throwable){f.delete();throw t}}}
        try{valid()}catch(t:Throwable){local.delete();throw t};files=if(tool==0)files+local else listOf(local);outputs=emptyList();status="${files.size} selected from Drive. Original unchanged."
    }}
}

@Composable
private fun AdditionalDrivePicker(images:Boolean,repo:com.ghostsensei.drive.data.DriveRepository,onClose:()->Unit,onPick:(ItemEntity)->Unit){
    val all by remember(repo){repo.dao.allItems("")}.collectAsState(initial=emptyList())
    val candidates=all.filter{if(images)it.mime.startsWith("image/") else it.mime=="application/pdf" || it.name.endsWith(".pdf",true)}
    AlertDialog(onDismissRequest=onClose,title={Text(if(images)"Choose Drive image" else "Choose Drive PDF")},text={Column(Modifier.heightIn(max=400.dp).verticalScroll(rememberScrollState())){if(candidates.isEmpty())Text("No matching files in the current account.");candidates.forEach{item->TextButton(onClick={onPick(item)}){Text(item.name)}}}},confirmButton={TextButton(onClick=onClose){Text("Cancel")}})
}
