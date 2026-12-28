package ru.urbelyx.staff.work

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.*
import ru.urbelyx.staff.design.ui.StaffUiTheme

/** Проверка Codex от 28.12: сигнал встал на место «Вернуть», нажатие в ту же точку его не принимает. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w411dp-h891dp-xxhdpi")
class AlarmTouchTest {
 @get:Rule val ui=createComposeRule()
 @Test fun samePoint(){
  val active=mutableStateOf(false)
  val state=SignalsState(null)
  val hits=mutableListOf<SignalAction>()
  val app=ForemanApplication(id=203,publicNumber="№203",status="awaiting_review",priority="normal",topic="Течь",address="Учебная, 1",description="Учебная заявка",createdAt="2026-12-28T09:00:00+05:00",updatedAt="2026-12-28T10:00:00+05:00",dueAt="2026-12-29T12:00:00+05:00",departmentId=1,departmentName="ЖЭУ",assigneeUserId=7,assigneeName="Работник",completionReportState="pending")
  val report=StaffCompletionReport(id=1,result="Готово",state="pending",reportedAt="2026-12-28T11:00:00+05:00",workerName="Работник",reviewedAt=null,reviewerName=null,reviewNote=null,attachments=emptyList())
  val gas=StaffSignal(id="g",kind="emergency",subjectId="t",taskId="t",taskNumber=203,title="Запах газа",address="Учебная, 1",serviceName="ЖЭУ",state="open",openedAt="2026-12-28T11:05:00+05:00",nextAt="2026-12-28T11:10:00+05:00",acceptedByName="",acceptedAt="",endedAt="",confirmed=false,reports=1,noDuty=false,unreached=false,handover=false,canAccept=true,canRelease=false,canConfirm=true,recipients=listOf(SignalRecipient("u","Учебный","duty","2026-12-28T11:05:00+05:00","")),dangers=listOf(SignalDanger("d1","газ",listOf("кухня"))))
  ui.setContent { StaffUiTheme {
   AdsReviewScreen(app,listOf(report),emptyList(),emptyMap(),null,true,false,null,null,{},{},{_,_->},{},{},alarm=active.value,
    extraActions={if(active.value) SignalBlock("Сигналы по заявке",listOf(gas),state,SignalActions({_,action,_->hits+=action},{}),inCard=true)})
  }}
  val before=ui.onNodeWithTag("ads_return_1").fetchSemanticsNode().boundsInRoot
  active.value=true
  ui.waitForIdle()
  val after=ui.onNodeWithTag("signal_accept_g").fetchSemanticsNode().boundsInRoot
  println("before=$before after=$after")
  ui.onRoot().performTouchInput {click(before.center)}
  ui.waitForIdle()
  println("hits=$hits")
  org.junit.Assert.assertFalse(hits.contains(SignalAction.ACCEPT))
 }
}
