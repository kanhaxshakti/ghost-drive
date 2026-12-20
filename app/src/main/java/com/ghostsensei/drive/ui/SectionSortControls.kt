package com.ghostsensei.drive.ui

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ghostsensei.drive.data.DriveItem
import com.ghostsensei.drive.ai.tr

/** Sorting never writes an order. Only deliberate edit actions persist it. */
internal class SectionSortState(initial: SortBy, val saveSort: (SortBy)->Unit, val saveOrder:(List<String>)->Unit, val previousOrder:()->List<String> = { emptyList() }) {
    var sort by mutableStateOf(initial); private set
    var editing by mutableStateOf(false); private set
    var orderVersion by mutableIntStateOf(0); private set
    fun choose(next:SortBy) { editing=false; sort=next; saveSort(next) }
    fun toggleEdit() { if(sort==SortBy.MY_ORDER) editing=!editing }
    fun lock() { editing=false }
    fun move(keys:List<String>,from:Int,to:Int) {
        if(!editing || sort!=SortBy.MY_ORDER || from !in keys.indices || to !in keys.indices || from==to)return
        val next=keys.toMutableList(); next.add(to,next.removeAt(from))
        saveOrder(mergeSectionOrder(previousOrder(),next));orderVersion++
    }
}

internal fun mergeSectionOrder(old:List<String>,next:List<String>):List<String> {
    val visible=next.toSet();val queue=next.iterator()
    val merged=old.map { if(it in visible && queue.hasNext()) queue.next() else it }.toMutableList()
    while(queue.hasNext())merged.add(queue.next())
    return merged.distinct()
}

@Composable
internal fun rememberSectionSort(vm:DriveViewModel, section:String, route:Any, legacyMyOrder:Boolean=false, legacyOrder:List<String> = emptyList()):SectionSortState {
    val state=remember(vm,section,route) {
        val initial=runCatching { SortBy.valueOf(vm.prefs.acctString("section_sort_$section",if(legacyMyOrder) "MY_ORDER" else "DATE")) }.getOrDefault(SortBy.DATE)
        SectionSortState(initial,{vm.prefs.setAcctString("section_sort_$section",it.name)},{vm.prefs.setAcctString("section_order_$section",it.joinToString("\n"))},{vm.prefs.acctString("section_order_$section").takeIf{it.isNotBlank()}?.split('\n') ?: legacyOrder})
    }
    DisposableEffect(state.editing) {
        vm.orderEditing.value = state.editing
        vm.finishOrderEdit.value = if (state.editing) ({ state.lock() }) else null
        if (state.editing) vm.selection.value = emptySet()
        onDispose { vm.orderEditing.value = false; vm.finishOrderEdit.value = null }
    }
    androidx.activity.compose.BackHandler(state.editing) { state.lock() }
    val visibleTab by vm.tab.collectAsState()
    val search by vm.searchActive.collectAsState()
    LaunchedEffect(visibleTab,search) { state.lock() }
    DisposableEffect(state){onDispose{state.lock()}}
    return state
}

internal fun sectionSorted(items:List<DriveItem>, sort:SortBy, saved:List<String>,folderBytes:Map<String,Long> = emptyMap()):List<DriveItem> = when(sort) {
    SortBy.DATE -> items.sortedByDescending { when(it){is DriveItem.File->it.f.date;is DriveItem.Folder->it.f.createdAt} }
    SortBy.NAME -> items.sortedBy { it.name.lowercase(java.util.Locale.ROOT) }
    SortBy.SIZE -> items.sortedByDescending { when(it){is DriveItem.File->it.f.size;is DriveItem.Folder->folderBytes[it.f.id] ?: 0L} }
    SortBy.MY_ORDER -> SectionOrder.apply(saved,items){it.key}
}

@Composable
internal fun SectionSortControls(sort:SortBy,editing:Boolean,onSort:(SortBy)->Unit,onEdit:()->Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(enabled=!editing,onClick={open=true}) { Text(when(sort){SortBy.DATE->"Newest first";SortBy.NAME->"Name";SortBy.SIZE->"Largest first";SortBy.MY_ORDER->"My order"});Spacer(Modifier.width(4.dp));Icon(Icons.Filled.SwapVert,null,Modifier.size(16.dp)) }
        DropdownMenu(expanded=open,onDismissRequest={open=false}) {
            SortBy.entries.forEach { next -> DropdownMenuItem(text={Text(when(next){SortBy.DATE->"Newest first";SortBy.NAME->"Name";SortBy.SIZE->"Largest first";SortBy.MY_ORDER->"My order"})},onClick={open=false;onSort(next)}) }
        }
    }
    if(sort==SortBy.MY_ORDER) TextButton(onClick=onEdit) { Text(if(editing) tr("Done","Ho gaya","पूर्ण") else tr("Edit order","Order badlein","क्रम बदलें")) }
}
