package com.ghostsensei.drive
import com.ghostsensei.drive.ui.*
import org.junit.Test
import org.junit.Assert.*
class ReorderMode122Test {
    @Test fun orderChangesOnlyWhileEditingAndDoneLocksIt() {
        var writes=0
        var latest=emptyList<String>()
        val state=SectionSortState(SortBy.MY_ORDER,{}, {writes++;latest=it})
        val keys=listOf("a","b","c")
        state.move(keys,2,0);assertEquals(0,writes)
        state.toggleEdit();state.move(keys,2,0)
        assertEquals(1,writes);assertEquals(listOf("c","a","b"),latest)
        state.lock();state.move(keys,0,2);assertEquals(1,writes);assertFalse(state.editing)
    }
    @Test fun sortingDoesNotWriteOrderAndCannotEnterEditOutsideCustomOrder() {
        var orderWrites=0
        val state=SectionSortState(SortBy.DATE,{}, {orderWrites++})
        state.toggleEdit();assertFalse(state.editing)
        state.choose(SortBy.MY_ORDER);state.toggleEdit();assertTrue(state.editing)
        state.choose(SortBy.NAME);assertFalse(state.editing);assertEquals(0,orderWrites)
    }
    @Test fun filteredReorderKeepsHiddenKeysAndNeverDuplicates() {
        assertEquals(listOf("c","hidden","a","b"),mergeSectionOrder(listOf("a","hidden","b","c"),listOf("c","a","b")))
    }
}
