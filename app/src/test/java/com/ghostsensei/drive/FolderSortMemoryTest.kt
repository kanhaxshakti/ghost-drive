package com.ghostsensei.drive
import com.ghostsensei.drive.ui.FolderSortMemory
import org.junit.Assert.*
import org.junit.Test
class FolderSortMemoryTest {
 @Test fun explicitRootNameSurvivesChildAndCustomOrderDefault() {
  val m=FolderSortMemory<String>();m.leave(null,"NAME")
  assertEquals("SIZE",m.enter("child"){"SIZE"});m.leave("child","DATE")
  assertEquals("NAME",m.enter(null){"MY_ORDER"})
  assertEquals("DATE",m.enter("child"){"MY_ORDER"})
 }
 @Test fun firstVisitUsesDefaultAndNestedBackKeepsEachSelection() {
  val m=FolderSortMemory<String>();assertEquals("MY_ORDER",m.enter(null){"MY_ORDER"})
  m.leave(null,"DATE");assertEquals("NAME",m.enter("parent"){"NAME"});m.leave("parent","SIZE")
  assertEquals("DATE",m.enter("grandchild"){"DATE"});m.leave("grandchild","NAME")
  assertEquals("SIZE",m.enter("parent"){"MY_ORDER"});assertEquals("DATE",m.enter(null){"MY_ORDER"})
 }
 @Test fun explicitMyOrderIsNotDeletedOrResetByNavigation() {
  val m=FolderSortMemory<String>();m.leave(null,"MY_ORDER");m.leave("child","NAME")
  repeat(100){assertEquals("MY_ORDER",m.enter(null){"DATE"});assertEquals("NAME",m.enter("child"){"SIZE"})}
 }
}
