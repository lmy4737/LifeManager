package com.lifemanager.app.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import com.lifemanager.app.ui.components.BulletItem
import com.lifemanager.app.ui.components.Footnote
import com.lifemanager.app.ui.components.PageContainer
import com.lifemanager.app.ui.components.PageHeader
import com.lifemanager.app.ui.components.SectionCard
import com.lifemanager.app.ui.components.SubPageScaffold

/** 导出 / 导入备份的教程（子界面：左上角返回箭头） */
@Composable
fun BackupTutorialScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SubPageScaffold(title = "导出 / 导入教程", onBack = onBack, modifier = modifier) { innerPadding ->
        PageContainer(modifier = Modifier.padding(innerPadding)) {
            PageHeader(
                title = "备份与恢复",
                subtitle = "换手机、重装 App 之前，先照着做一遍备份，数据不会丢。",
            )

            SectionCard(title = "一、导出备份（把全部数据存成一个文件）") {
                BulletItem("1. 打开「设置」，往下找到「备份与恢复」，点「导出备份」。")
                BulletItem("2. 手机会弹出系统的保存界面，文件名已经填好：「人生管理器-备份-日期.json」，不用改。")
                BulletItem("3. 选一个自己能找到的位置（默认的「下载」文件夹就可以），点「保存」。")
                BulletItem("4. 屏幕下方出现「已导出备份」就成功了。")
                BulletItem("5. 这个 .json 文件就是你的备份。传到新手机：用微信文件传输助手、QQ、网盘或数据线，像发普通文件一样发过去。")
            }

            SectionCard(title = "二、导入备份（把数据恢复到新手机）") {
                BulletItem("1. 先把备份文件 .json 存到手机里：微信收到文件后，点「保存到手机」，确认文件管理器里能找到它。")
                BulletItem("2. 打开「设置」，往下找到「备份与恢复」，点「导入备份」。")
                BulletItem("3. 系统文件选择器会弹出来，找到那个「人生管理器-备份-日期.json」，点一下选中。")
                BulletItem("4. 会先弹出一个确认框，提醒你导入会覆盖本机现有数据；点「确认导入」。")
                BulletItem("5. 屏幕下方出现「导入成功」后，设置、自定义背景、今日待办、文档、健身记录、私密记录会立刻变成备份里的内容。")
                BulletItem("6. 如果提示「导入失败」，说明选的文件不是人生管理器的备份文件（或文件损坏），重新选对文件即可。")
            }

            SectionCard(title = "三、要知道的几点") {
                BulletItem("导入是「覆 盖」：会先用备份里的内容替换本机的设置、自定义背景、今日待办、文档、健身记录（含动作图片）、私密记录（含各阶段下数），本机原来的数据会被清掉，不能撤销。")
                BulletItem("备份里包含：设置项（导航显隐、主题、液态玻璃不透明度、时间格式）、自定义背景图（已归一化压缩，没设置则为空）、今日待办、文档仓库的全部 .md 文档、健身的动作/图片/训练计划与各天安排、私密记录的全部记录与阶段（开始时间、时长、刺激强度、是否射精、各阶段下数）。")
                BulletItem("旧版本 App 导出的备份也能导入：v1 只恢复设置；v2 恢复设置、今日待办、文档与健身；v3 再额外恢复私密记录。导入 v1/v2/v3 旧备份时，本机已设置的自定义背景会原样保留。")
                BulletItem("如果备份里有很多动作图片，文件会变大一些，用微信传文件、网盘或数据线都可以。")
                BulletItem("建议每次系统大改之前、换手机之前，都先导出一次。")
            }

            Footnote("提示：备份文件只有人生管理器自己认识，别的 App 打不开是正常的。")
        }
    }
}