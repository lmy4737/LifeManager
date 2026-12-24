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

            SectionCard(title = "一、导出备份（把数据存成一个文件）") {
                BulletItem("1. 打开「设置」，往下找到「备份与恢复」，点「导出备份」。")
                BulletItem("2. 手机会弹出系统的保存界面，文件名已经填好：「人生管理器-备份-日期.json」，不用改。")
                BulletItem("3. 选一个自己能找到的位置（默认的「下载」文件夹就可以），点「保存」。")
                BulletItem("4. 屏幕下方出现「已导出备份」就成功了。")
                BulletItem("5. 这个 .json 文件就是你的备份。传到新手机：用微信文件传输助手、QQ、网盘或数据线，像发普通文件一样发过去。")
            }

            SectionCard(title = "二、导入备份（把设置恢复到新手机）") {
                BulletItem("1. 先把备份文件 .json 存到手机里：微信收到文件后，点「保存到手机」，确认文件管理器里能找到它。")
                BulletItem("2. 打开「设置」，往下找到「备份与恢复」，点「导入备份」。")
                BulletItem("3. 系统文件选择器会弹出来，找到那个「人生管理器-备份-日期.json」，点一下选中。")
                BulletItem("4. 屏幕下方出现「导入成功」后，模块显隐、主题、玻璃不透明度、时间格式会立刻按备份生效。")
                BulletItem("5. 如果提示「导入失败」，说明选的文件不是人生管理器导出的备份，重新选对文件即可。")
            }

            SectionCard(title = "三、要知道的几点") {
                BulletItem("导入会覆盖当前的设置项，但不会删除你已有的记录数据。")
                BulletItem("目前备份里只含设置项（导航显隐、主题、液态玻璃不透明度、时间格式）。今日待办、健身、文档、私密记录的数据备份，会在这些模块做完后统一接进同一个「导出备份」按钮。")
                BulletItem("备份文件很小，可以直接微信发给自己；文件名里带日期，方便分清新旧。")
                BulletItem("建议每次系统大改之前、换手机之前，都先导出一次。")
            }

            Footnote("提示：备份文件只有人生管理器自己认识，别的 App 打不开是正常的。")
        }
    }
}