package com.warsha.nativeapp

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.warsha.nativeapp.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.io.File
import java.util.Locale

private val LocalAppLanguage = staticCompositionLocalOf { "ar" }
@Composable private fun localized(value: String): String =
    if (LocalAppLanguage.current == "en") EnglishTranslations[value] ?: value else value

private val Brand = Color(0xFF3B5B92)
private val Bg = Color(0xFFF4F5F7)
private val PlexFontFamily = FontFamily(Font(R.font.ibm_plex_sans_arabic_regular))
private val AppTypography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = PlexFontFamily),
        displayMedium = base.displayMedium.copy(fontFamily = PlexFontFamily),
        displaySmall = base.displaySmall.copy(fontFamily = PlexFontFamily),
        headlineLarge = base.headlineLarge.copy(fontFamily = PlexFontFamily),
        headlineMedium = base.headlineMedium.copy(fontFamily = PlexFontFamily),
        headlineSmall = base.headlineSmall.copy(fontFamily = PlexFontFamily),
        titleLarge = base.titleLarge.copy(fontFamily = PlexFontFamily, fontSize = 16.sp, lineHeight = 24.sp),
        titleMedium = base.titleMedium.copy(fontFamily = PlexFontFamily, fontSize = 15.sp, lineHeight = 22.sp),
        titleSmall = base.titleSmall.copy(fontFamily = PlexFontFamily),
        bodyLarge = base.bodyLarge.copy(fontFamily = PlexFontFamily, fontSize = 14.sp, lineHeight = 21.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = PlexFontFamily, fontSize = 14.sp, lineHeight = 21.sp),
        bodySmall = base.bodySmall.copy(fontFamily = PlexFontFamily, fontSize = 12.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontFamily = PlexFontFamily),
        labelMedium = base.labelMedium.copy(fontFamily = PlexFontFamily),
        labelSmall = base.labelSmall.copy(fontFamily = PlexFontFamily)
    )
}

private fun decimalOrNull(raw: String): Double? {
    val digits = "٠١٢٣٤٥٦٧٨٩"
    val persian = "۰۱۲۳۴۵۶۷۸۹"
    val normalized = buildString {
        raw.trim().forEach { ch ->
            when {
                ch in digits -> append(digits.indexOf(ch))
                ch in persian -> append(persian.indexOf(ch))
                ch == '٫' -> append('.')
                ch == '٬' -> Unit
                else -> append(ch)
            }
        }
    }
    return normalized.toDoubleOrNull()
}

class MainActivity : ComponentActivity() {
    private val db by lazy { WarshaDatabase.get(this) }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { WarshaApp(db, this) } }
}

private enum class Screen(val title: String) {
    Summary("الملخص"), Buy("المشتريات"), Return("مرتجع مورد"), Make("التصنيع"), Sell("المبيعات"), Money("المصروفات والمدفوعات"), Items("الأصناف"), Accounts("الحسابات"), Reports("التقارير"), Settings("الإعدادات")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WarshaApp(db: WarshaDatabase, context: Context) {
    val dao = db.dao()
    val materials by dao.materials().collectAsStateWithLifecycle(emptyList())
    val products by dao.products().collectAsStateWithLifecycle(emptyList())
    val accounts by dao.accounts().collectAsStateWithLifecycle(emptyList())
    val operations by dao.allOperationsFlow().collectAsStateWithLifecycle(emptyList())
    var screen by remember { mutableStateOf(Screen.Summary) }
    var message by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingRestore by remember { mutableStateOf<LegacyJson.Snapshot?>(null) }
    var selectedAccount by remember { mutableStateOf<AccountEntity?>(null) }
    val activeAccount = selectedAccount?.let { selected -> accounts.firstOrNull { it.name == selected.name } ?: selected }
    var selectedMonth by remember { mutableStateOf(LocalDate.now().toString().take(7)) }
    val prefs = remember { context.getSharedPreferences("warsha_native_state", Context.MODE_PRIVATE) }
    val undoFile = remember { File(context.filesDir, "undo_snapshot.json") }
    var undoAvailable by remember { mutableStateOf(undoFile.exists()) }
    var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", false)) }
    var accent by remember { mutableStateOf(prefs.getString("accent", "blue") ?: "blue") }
    var language by remember { mutableStateOf(prefs.getString("language", "ar") ?: "ar") }
    var fontScale by remember { mutableStateOf(prefs.getFloat("font_scale", 1f)) }
    var pinConfigured by remember { mutableStateOf(prefs.contains("pin_hash")) }
    var unlocked by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    fun runTask(trackUndo: Boolean = true, block: suspend () -> Unit) { if (busy) return; scope.launch {
        busy = true
        runCatching {
            val before = if (trackUndo) BackupJson.export(dao) else null
            block()
            if (before != null) {
                withContext(Dispatchers.IO) { undoFile.writeText(before, Charsets.UTF_8) }
                undoAvailable = true
            } else {
                withContext(Dispatchers.IO) { undoFile.delete() }
                undoAvailable = false
            }
        }.onSuccess { message = "تم التسجيل بنجاح ✓" }.onFailure { message = it.message ?: "حدث خطأ أثناء الحفظ" }
        busy = false
    } }
    fun undoLast() { if (busy || !undoFile.exists()) return; scope.launch {
        busy = true
        runCatching {
            val raw = withContext(Dispatchers.IO) { undoFile.readText(Charsets.UTF_8) }
            BackupJson.restore(db, LegacyJson.parse(raw))
            withContext(Dispatchers.IO) { undoFile.delete() }
        }.onSuccess { undoAvailable = false; message = "تم التراجع عن آخر عملية ✓" }
            .onFailure { message = "تعذر التراجع: ${it.message}" }
        busy = false
    } }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            busy = true; status = "جاري تجهيز ورفع ملف النسخة..."
            runCatching {
                val json = BackupJson.export(dao)
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) } ?: error("تعذر فتح مكان حفظ النسخة") }
            }.onSuccess { status = "تم حفظ ملف النسخة بنجاح. يمكنك فتحه من Google Drive لاحقًا." }.onFailure { status = "فشل حفظ النسخة: ${it.message}" }
            busy = false
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true; status = "جاري تنزيل وقراءة ملف النسخة..."
            runCatching {
                val raw = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: error("تعذر قراءة الملف") }
                require(raw.isNotBlank() && raw.length <= 50_000_000) { "حجم الملف غير صالح" }
                LegacyJson.parse(raw)
            }.onSuccess { pendingRestore = it; status = "تم تنزيل الملف والتحقق منه. أكّد الاستيراد للمتابعة." }.onFailure { status = "تعذر استيراد الملف: ${it.message}" }
            busy = false
        }
    }

    val accentColor = when(accent) {
        "green" -> if (darkTheme) Color(0xFF5EEAD4) else Color(0xFF0D6B60)
        "purple" -> if (darkTheme) Color(0xFFC4B5FD) else Color(0xFF6529C9)
        "orange" -> if (darkTheme) Color(0xFFFCBF7A) else Color(0xFFA4510A)
        else -> if (darkTheme) Color(0xFF9DB8EA) else Brand
    }
    val appColors = if (darkTheme) darkColorScheme(
        primary = accentColor, background = Color(0xFF14161B), surface = Color(0xFF1F232B),
        onBackground = Color(0xFFECEEF2), onSurface = Color(0xFFECEEF2), error = Color(0xFFFF9C90)
    ) else lightColorScheme(
        primary = accentColor, background = Bg, surface = Color.White,
        onBackground = Color(0xFF1F2733), onSurface = Color(0xFF1F2733), error = Color(0xFFB42318)
    )
    MaterialTheme(colorScheme = appColors, typography = AppTypography) {
      CompositionLocalProvider(
        LocalAppLanguage provides language,
        LocalDensity provides Density(density = LocalDensity.current.density, fontScale = fontScale),
        LocalLayoutDirection provides if (language == "en") LayoutDirection.Ltr else LayoutDirection.Rtl
      ) {
       ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(Modifier.width(250.dp)) {
                Text(localized("تكاليف"), modifier = Modifier.padding(20.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                listOf(Screen.Summary, Screen.Buy, Screen.Return, Screen.Make, Screen.Sell, Screen.Money, Screen.Items, Screen.Accounts, Screen.Reports, Screen.Settings).forEach { destination ->
                    NavigationDrawerItem(
                        label = { Text(localized(destination.title)) },
                        selected = screen == destination,
                        onClick = { screen = destination; selectedAccount = null; scope.launch { drawerState.close() } },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
            }
        }
       ) {
        Scaffold(topBar = {
            CenterAlignedTopAppBar(title = { Text(localized("تكاليف"), fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onClick = { scope.launch { drawerState.open() } }) { Icon(Icons.Default.Menu, contentDescription = localized("القائمة")) } }, actions = { IconButton(onClick = { unlocked = false }) { Icon(Icons.Default.Lock, contentDescription = localized("قفل التطبيق")) } }) })
{ padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
              Column(Modifier.fillMaxWidth().widthIn(max = 520.dp)) {
                if (message.isNotBlank()) Text(message, color = if(message.contains("✓")) Color(0xFF16835D) else MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                when (screen) {
                    Screen.Summary -> SummaryScreen(materials, products, accounts, operations, selectedMonth, { selectedMonth = it }, undoAvailable, ::undoLast, { screen = Screen.Buy }, { screen = Screen.Make }, { screen = Screen.Sell }, { screen = Screen.Money })
                    Screen.Items -> ItemsScreen(materials, products, { n,u -> runTask(trackUndo = false) { TransactionRepository(db).createMaterial(n,u) } }, { n -> runTask(trackUndo = false) { TransactionRepository(db).createProduct(n) } })
                    Screen.Accounts -> if (selectedAccount == null) AccountsScreen(accounts, { n,t,p -> runTask(trackUndo = false) { TransactionRepository(db).createAccount(n,t,p) } }, { selectedAccount = it }) else AccountStatementScreen(activeAccount!!, operations, selectedMonth, { selectedMonth = it }, { selectedAccount = null })
                    Screen.Buy -> BuyScreen(materials, accounts.filter { it.type == "s" }, operations, selectedMonth, { selectedMonth = it }, { a,m,q,t,p,d -> runTask { TransactionRepository(db).buyMaterial(a,m,q,t,p,d) } })
                    Screen.Return -> ReturnScreen(materials, accounts.filter { it.type == "s" }, operations, selectedMonth, { selectedMonth = it }, { a,m,q,t,d -> runTask { TransactionRepository(db).returnMaterial(a,m,q,t,d) } })
                    Screen.Make -> MakeScreen(materials, products, operations, selectedMonth, { selectedMonth = it }, { p,q,used,l,e,o,d -> runTask { TransactionRepository(db).manufacture(p,q,used,l,e,o,d) } })
                    Screen.Sell -> SellScreen(products, accounts.filter { it.type == "c" }, operations, selectedMonth, { selectedMonth = it }, { a,p,q,t,r,d -> runTask { TransactionRepository(db).sellProduct(a,p,q,t,r,d) } })
                    Screen.Money -> MoneyScreen(accounts, operations, selectedMonth, { selectedMonth = it }, { n,t,d -> runTask { TransactionRepository(db).expense(n,t,d) } }, { a,v,k,d -> runTask { TransactionRepository(db).accountMovement(a,v,k,d) } })
                    Screen.Reports -> ReportsScreen(operations, selectedMonth, { selectedMonth = it }, materials, products, accounts)
                    Screen.Settings -> SettingsScreen(status, busy, darkTheme, accent, language, fontScale,
                        { darkTheme = it; prefs.edit().putBoolean("dark_theme", it).apply() },
                        { accent = it; prefs.edit().putString("accent", it).apply() },
                        { language = it; prefs.edit().putString("language", it).apply() },
                        { fontScale = it; prefs.edit().putFloat("font_scale", it).apply() },
                        { exportLauncher.launch("takaleef-backup-${LocalDate.now()}.json") },
                        { importLauncher.launch(arrayOf("application/json", "text/*", "*/*")) })
                }
              }
            }
        }
        if (!pinConfigured || !unlocked) {
            LockGate(
                setup = !pinConfigured,
                ownerName = prefs.getString("owner_name", "") ?: "",
                onCreate = { user, password ->
                    val (salt, hash) = AppPassword.create(password.toCharArray())
                    prefs.edit().putString("owner_name", user.trim()).putString("pin_salt", salt).putString("pin_hash", hash).apply()
                    pinConfigured = true; unlocked = true
                },
                onVerify = { password ->
                    val ok = AppPassword.verify(password.toCharArray(), prefs.getString("pin_salt", "") ?: "", prefs.getString("pin_hash", "") ?: "")
                    if (ok) unlocked = true
                    ok
                },
                onReset = {
                    scope.launch {
                        runCatching { BackupJson.clearAll(db) }
                            .onSuccess {
                                prefs.edit().remove("owner_name").remove("pin_salt").remove("pin_hash").apply()
                                pinConfigured = false
                                unlocked = false
                                selectedAccount = null
                                undoFile.delete()
                                undoAvailable = false
                                message = "تم مسح البيانات وإعادة إعداد التطبيق"
                            }
                            .onFailure { message = "تعذر مسح البيانات: ${it.message}" }
                    }
                }
            )
        }
        pendingRestore?.let { snapshot -> AlertDialog(onDismissRequest = { pendingRestore = null }, title = { Text(localized("تأكيد استعادة النسخة")) }, text = { Text(localized("سيتم استبدال البيانات الحالية ببيانات الملف. يُفضّل حفظ نسخة من بياناتك الحالية أولًا.")) }, confirmButton = { TextButton(onClick = { pendingRestore = null; scope.launch { busy = true; status = "جاري استعادة البيانات..."; runCatching { BackupJson.restore(db, snapshot); undoFile.delete(); undoAvailable = false }.onSuccess { status = "تم تنزيل النسخة واستعادة البيانات بنجاح ✓" }.onFailure { status = "فشلت الاستعادة: ${it.message}" }; busy = false } }) { Text(localized("استعادة")) } }, dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text(localized("إلغاء")) } }) }
       }
      }
    }
}

@Composable private fun LockGate(setup:Boolean,ownerName:String,onCreate:(String,String)->Unit,onVerify:(String)->Boolean,onReset:()->Unit) {
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var resetArmed by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = {},
        title = { Text(localized(if (setup) "إعداد قفل التطبيق" else "أهلاً") + if (!setup && ownerName.isNotBlank()) " $ownerName" else "") },
        text = { Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if (setup) OutlinedTextField(user,{user=it},label={Text(localized("اسم المستخدم"))},singleLine=true,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(password,{password=it},label={Text(localized("كلمة المرور"))},singleLine=true,modifier=Modifier.fillMaxWidth(),visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
            if (setup) OutlinedTextField(confirm,{confirm=it},label={Text(localized("تأكيد كلمة المرور"))},singleLine=true,modifier=Modifier.fillMaxWidth(),visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
            if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            Text(localized(if(setup) "سيتم حفظ كلمة المرور بشكل مشتق وآمن على الجهاز، ولن يتم إرسالها لأي مكان." else "أدخل كلمة المرور لفتح بيانات الورشة."),style=MaterialTheme.typography.bodySmall)
        } },
        confirmButton = { TextButton(onClick={
            if (setup) {
                if (user.isBlank()) error="أدخل اسم المستخدم"
                else if (password.length < 4) error="كلمة المرور يجب ألا تقل عن 4 أحرف أو أرقام"
                else if (password != confirm) error="كلمتا المرور غير متطابقتين"
                else onCreate(user,password)
            } else if (!onVerify(password)) error="كلمة المرور غير صحيحة"
        }) { Text(localized(if(setup) "حفظ وبدء الاستخدام" else "فتح التطبيق")) } },
        dismissButton = { if (!setup) TextButton(onClick={
            if (!resetArmed) { resetArmed = true; error = "سيتم مسح جميع البيانات! اضغط مرة أخرى للتأكيد" }
            else { onReset(); error = ""; resetArmed = false }
        }) { Text(localized(if(resetArmed) "تأكيد مسح البيانات" else "نسيت كلمة المرور")) } }
    )
}

@Composable private fun SummaryScreen(m: List<MaterialEntity>, p: List<ProductEntity>, a: List<AccountEntity>, ops: List<OperationEntity>, month: String, onMonth: (String)->Unit, undoAvailable: Boolean, onUndo:()->Unit, onBuy:()->Unit, onMake:()->Unit, onSell:()->Unit, onExpense:()->Unit) {
    val monthly = ops.filter { it.date.startsWith(month) }
    val sales = monthly.filter { it.kind == "sell" }.sumOf { it.total }; val expenses = monthly.filter { it.kind == "exp" }.sumOf { it.total }; val cogs = monthly.filter { it.kind == "sell" }.sumOf { it.cost }
    val receivables = a.filter { it.balance > 0 }.sumOf { it.balance }; val payables = -a.filter { it.balance < 0 }.sumOf { it.balance }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(16.dp)) {
        item { Text(localized("نظرة عامة"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { Box(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Brand, Color(0xFF121A35))), RoundedCornerShape(24.dp)).padding(18.dp)) { Column(verticalArrangement=Arrangement.spacedBy(10.dp)) { Text(localized("ملخص الشهر"),color=Color.White,fontWeight=FontWeight.Bold); MonthField(month,onMonth); Text(localized(if(sales-cogs-expenses>=0)"صافي الربح" else "صافي الخسارة"),color=Color.White.copy(alpha=.8f)); Text(money(kotlin.math.abs(sales-cogs-expenses)),color=Color.White,style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold); Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { HeroMetric("المبيعات",sales,Modifier.weight(1f)); HeroMetric("تكلفة المبيعات",cogs,Modifier.weight(1f)) }; Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) { HeroMetric("المصروفات",expenses,Modifier.weight(1f)); HeroMetric("صافي الحركة",sales-cogs-expenses,Modifier.weight(1f)) } } } }
        item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MetricCard("مستحقات لنا", receivables, Modifier.weight(1f)); MetricCard("مستحقات علينا", payables, Modifier.weight(1f)) } }
        item { CardForm { Text(localized("إضافة سريعة"), fontWeight = FontWeight.Bold); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Button(onClick=onBuy, modifier=Modifier.weight(1f)){Text(localized("شراء"))}; Button(onClick=onMake, modifier=Modifier.weight(1f)){Text(localized("تصنيع"))} }; Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { OutlinedButton(onClick=onSell, modifier=Modifier.weight(1f)){Text(localized("بيع"))}; OutlinedButton(onClick=onExpense, modifier=Modifier.weight(1f)){Text(localized("مصروف"))} } } }
        item { Text(localized("المخزون"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        item { Text("${m.size} ${localized("خامة")} • ${p.size} ${localized("منتج")} • ${a.size} ${localized("حساب")}") }
        item { Text(localized("آخر العمليات"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
        items(ops.take(12)) { op -> ElevatedCard(Modifier.fillMaxWidth()) { ListItem(headlineContent = { Text(op.name, fontWeight = FontWeight.SemiBold) }, supportingContent = { Text("${op.date} • ${localized(operationName(op.kind))}${if(op.accountName.isNotBlank()) " • ${op.accountName}" else ""}") }, trailingContent = { Text(money(op.total), color = Brand, fontWeight = FontWeight.Bold) }) } }
        if (undoAvailable) item { OutlinedButton(onClick=onUndo, modifier=Modifier.fillMaxWidth()) { Icon(Icons.Default.Undo, null); Spacer(Modifier.width(8.dp)); Text(localized("تراجع عن آخر عملية")) } }
        if (ops.isEmpty()) item { EmptyHint("ابدأ بإضافة الأصناف والحسابات ثم سجّل العمليات.") }
    }
}

@Composable private fun MonthField(value:String,onChange:(String)->Unit){OutlinedTextField(value,onChange,label={Text(localized("الشهر (YYYY-MM)"))},modifier=Modifier.fillMaxWidth(),singleLine=true)}
@Composable private fun HeroMetric(label:String,value:Double,modifier:Modifier=Modifier){Column(modifier.background(Color.White.copy(alpha=.12f),RoundedCornerShape(14.dp)).padding(10.dp)){Text(localized(label),color=Color.White.copy(alpha=.78f),style=MaterialTheme.typography.labelSmall);Text(money(value),color=Color.White,fontWeight=FontWeight.Bold)}}

@Composable private fun MetricCard(title: String, value: Double, modifier: Modifier = Modifier) { ElevatedCard(modifier, shape = RoundedCornerShape(16.dp)) { Column(Modifier.padding(12.dp)) { Text(localized(title), color = Color(0xFF667085)); Spacer(Modifier.height(6.dp)); Text(money(value), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Brand) } } }

@Composable private fun ItemsScreen(m: List<MaterialEntity>, p: List<ProductEntity>, onAddMaterial: (String,String)->Unit, onAddProduct: (String)->Unit) {
    var name by remember { mutableStateOf("") }; var unit by remember { mutableStateOf("كيلو") }; var product by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) {
        item { Text(localized("الخامات"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { CardForm { OutlinedTextField(name,{name=it},label={Text(localized("اسم خامة جديدة"))},modifier=Modifier.fillMaxWidth()); OutlinedTextField(unit,{unit=it},label={Text(localized("الوحدة"))},modifier=Modifier.fillMaxWidth()); Button(onClick={onAddMaterial(name,unit);name=""},modifier=Modifier.fillMaxWidth()){Text(localized("إضافة الخامة"))} } }
        items(m) { x -> ListItem(headlineContent={Text(x.name)}, supportingContent={Text("${x.unit} • ${localized("تكلفة الوحدة")} ${money(x.unitCost)}")}, trailingContent={Text(qty(x.quantity))}) }
        item { Divider(); Text(localized("المنتجات"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { OutlinedTextField(product,{product=it},label={Text(localized("اسم منتج جديد"))},modifier=Modifier.fillMaxWidth()); Button(onClick={onAddProduct(product);product=""},modifier=Modifier.fillMaxWidth()){Text(localized("إضافة المنتج"))} }
        items(p) { x -> ListItem(headlineContent={Text(x.name)}, supportingContent={Text("${localized("تكلفة الوحدة")} ${money(x.unitCost)}")}, trailingContent={Text(qty(x.quantity))}) }
    }
}

@Composable private fun AccountsScreen(accounts: List<AccountEntity>, onAdd: (String,String,String)->Unit, onOpen:(AccountEntity)->Unit) {
    var name by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }; var type by remember { mutableStateOf("c") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement=Arrangement.spacedBy(8.dp), contentPadding=PaddingValues(16.dp)) {
        item { Text(localized("الحسابات"), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
        item { CardForm { OutlinedTextField(name,{name=it},label={Text(localized("الاسم"))},modifier=Modifier.fillMaxWidth()); OutlinedTextField(phone,{phone=it},label={Text(localized("التليفون (اختياري)"))},modifier=Modifier.fillMaxWidth()); Row { FilterChip(type=="c",{type="c"},label={Text(localized("عميل"))}); Spacer(Modifier.width(8.dp)); FilterChip(type=="s",{type="s"},label={Text(localized("مورد"))}) }; Button(onClick={onAdd(name,type,phone);name="";phone=""},modifier=Modifier.fillMaxWidth()){Text(localized("إضافة حساب"))} } }
        items(accounts) { a -> ElevatedCard(onClick={onOpen(a)}, modifier=Modifier.fillMaxWidth()) { ListItem(headlineContent={Text(a.name)}, supportingContent={Text((if(a.type=="c") "عميل" else "مورد") + if(a.phone.isNotBlank()) " • ${a.phone}" else " • اضغط لفتح كشف الحساب")}, trailingContent={Text(money(a.balance),color=if(a.balance>=0) Brand else Color(0xFFB3261E))}) } }
    }
}

@Composable private fun BuyScreen(materials: List<MaterialEntity>, suppliers: List<AccountEntity>, ops:List<OperationEntity>, month:String, onMonth:(String)->Unit, onSave: (String,String,Double,Double,Double,String)->Unit) {
    var account by remember { mutableStateOf("") }; var material by remember { mutableStateOf("") }; var q by remember { mutableStateOf("") }; var total by remember { mutableStateOf("") }; var paid by remember { mutableStateOf("") }; var date by remember { mutableStateOf(LocalDate.now().toString()) }
    OperationForm("شراء خامة", ops, month, onMonth, setOf("buy")) { AccountPicker("المورد", suppliers.map{it.name}, account){account=it}; ItemPicker("الخامة",materials.map{it.name},material){material=it}; NumberField("الكمية",q){q=it}; NumberField("إجمالي السعر",total){total=it}; NumberField("المبلغ المدفوع (اتركه فارغًا للدفع بالكامل)",paid){paid=it}; DateField(date){date=it}; Button(onClick={val t=decimalOrNull(total)?:0.0;onSave(account,material,decimalOrNull(q)?:0.0,t,decimalOrNull(paid)?:t,date)},modifier=Modifier.fillMaxWidth()){Text(localized("تسجيل الشراء"))} }
}

@Composable private fun ReturnScreen(materials: List<MaterialEntity>, suppliers: List<AccountEntity>, ops:List<OperationEntity>, month:String, onMonth:(String)->Unit, onSave: (String,String,Double,Double,String)->Unit) {
    var account by remember { mutableStateOf("") }; var material by remember { mutableStateOf("") }; var q by remember { mutableStateOf("") }; var total by remember { mutableStateOf("") }; var date by remember { mutableStateOf(LocalDate.now().toString()) }
    OperationForm("مرتجع لمورد", ops, month, onMonth, setOf("ret")) { AccountPicker("المورد",suppliers.map{it.name},account){account=it}; ItemPicker("الخامة المرتجعة",materials.map{it.name},material){material=it}; NumberField("الكمية",q){q=it}; NumberField("قيمة المرتجع",total){total=it}; DateField(date){date=it}; Button(onClick={onSave(account,material,decimalOrNull(q)?:0.0,decimalOrNull(total)?:0.0,date)},modifier=Modifier.fillMaxWidth()){Text(localized("تسجيل المرتجع"))} }
}

@Composable private fun MakeScreen(materials: List<MaterialEntity>, products: List<ProductEntity>, ops:List<OperationEntity>, month:String, onMonth:(String)->Unit, onSave: (String,Double,Map<String,Double>,Double,Double,Double,String)->Unit) {
    var product by remember { mutableStateOf("") }; var q by remember { mutableStateOf("") }; var material by remember { mutableStateOf("") }; var materialQty by remember { mutableStateOf("") }; var used by remember { mutableStateOf(mapOf<String,Double>()) }; var labor by remember { mutableStateOf("0") }; var utilities by remember { mutableStateOf("0") }; var other by remember { mutableStateOf("0") }; var date by remember { mutableStateOf(LocalDate.now().toString()) }
    OperationForm("تصنيع", ops, month, onMonth, setOf("make")) { ItemPicker("المنتج",products.map{it.name},product){product=it}; NumberField("عدد القطع المنتجة",q){q=it}; Divider(); Text(localized("الخامات المستخدمة"),fontWeight=FontWeight.Bold); ItemPicker("الخامة",materials.map{it.name},material){material=it}; NumberField("الكمية المستخدمة",materialQty){materialQty=it}; OutlinedButton(onClick={val v=decimalOrNull(materialQty);if(material.isNotBlank()&&v!=null&&v>0){used=used+(material to ((used[material]?:0.0)+v));materialQty=""}},modifier=Modifier.fillMaxWidth()){Text(localized("إضافة الخامة"))}; used.forEach{(n,v)->ListItem(headlineContent={Text(n)},supportingContent={Text("${localized("الكمية:")} ${qty(v)}")},trailingContent={TextButton(onClick={used=used-n}){Text(localized("حذف"))}})}; Divider(); NumberField("عمالة",labor){labor=it}; NumberField("كهرباء ومياه",utilities){utilities=it}; NumberField("تكاليف أخرى",other){other=it}; DateField(date){date=it}; Button(onClick={onSave(product,decimalOrNull(q)?:0.0,used,decimalOrNull(labor) ?: if (labor.isBlank()) 0.0 else Double.NaN,decimalOrNull(utilities) ?: if (utilities.isBlank()) 0.0 else Double.NaN,decimalOrNull(other) ?: if (other.isBlank()) 0.0 else Double.NaN,date);used=emptyMap()},modifier=Modifier.fillMaxWidth()){Text(localized("تسجيل التصنيع"))} }
}

@Composable private fun SellScreen(products: List<ProductEntity>, customers: List<AccountEntity>, ops:List<OperationEntity>, month:String, onMonth:(String)->Unit, onSave: (String,String,Double,Double,Double,String)->Unit) {
    var account by remember { mutableStateOf("") }; var product by remember { mutableStateOf("") }; var q by remember { mutableStateOf("") }; var total by remember { mutableStateOf("") }; var received by remember { mutableStateOf("") }; var date by remember { mutableStateOf(LocalDate.now().toString()) }
    OperationForm("بيع منتج", ops, month, onMonth, setOf("sell")) { AccountPicker("العميل",customers.map{it.name},account){account=it}; ItemPicker("المنتج",products.map{it.name},product){product=it}; NumberField("الكمية",q){q=it}; NumberField("إجمالي البيع",total){total=it}; NumberField("المبلغ المستلم (اتركه فارغًا للتحصيل بالكامل)",received){received=it}; DateField(date){date=it}; Button(onClick={val t=decimalOrNull(total)?:0.0;onSave(account,product,decimalOrNull(q)?:0.0,t,decimalOrNull(received)?:t,date)},modifier=Modifier.fillMaxWidth()){Text(localized("تسجيل البيع"))} }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun MoneyScreen(accounts: List<AccountEntity>, ops:List<OperationEntity>, month:String, onMonth:(String)->Unit, onExpense:(String,Double,String)->Unit, onMove:(String,Double,String,String)->Unit) {
    var title by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var date by remember { mutableStateOf(LocalDate.now().toString()) }; var account by remember { mutableStateOf("") }; var action by remember { mutableStateOf("in") }; var movementAmount by remember { mutableStateOf("") }
    OperationForm("المصروفات", ops, month, onMonth, setOf("exp","debt")) { NumberField("اسم المصروف",title,{title=it},numeric=false); NumberField("المبلغ",amount){amount=it}; DateField(date){date=it}; Button(onClick={onExpense(title,decimalOrNull(amount)?:0.0,date);title="";amount=""},modifier=Modifier.fillMaxWidth()){Text(localized("تسجيل المصروف"))}; Divider(); Text(localized("التحصيل والسداد والأرصدة السابقة"),fontWeight=FontWeight.Bold); AccountPicker("الحساب",accounts.map{it.name},account){account=it}; var expanded by remember { mutableStateOf(false) }; ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}) { OutlinedTextField(when(action){"in"->"تحصيل مبلغ";"out"->"سداد مبلغ";"opening_in"->"رصيد سابق لنا عنده";else->"رصيد سابق له علينا"},{},readOnly=true,label={Text(localized("نوع الحركة"))},modifier=Modifier.menuAnchor().fillMaxWidth()); ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}) { listOf("in" to "تحصيل مبلغ","out" to "سداد مبلغ","opening_in" to "رصيد سابق لنا عنده","opening_out" to "رصيد سابق له علينا").forEach{(k,v)->DropdownMenuItem(text={Text(v)},onClick={action=k;expanded=false})} } }; NumberField("المبلغ",movementAmount){movementAmount=it}; Button(onClick={onMove(account,decimalOrNull(movementAmount)?:0.0,action,date);movementAmount=""},modifier=Modifier.fillMaxWidth()){Text(localized("تسجيل الحركة"))} }
}

@Composable private fun SettingsScreen(status:String,busy:Boolean,dark:Boolean,accent:String,language:String,fontScale:Float,onDark:(Boolean)->Unit,onAccent:(String)->Unit,onLanguage:(String)->Unit,onFontScale:(Float)->Unit,onBackup:()->Unit,onRestore:()->Unit) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Text(localized("الإعدادات"),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold) }
        item { Text(localized("البيانات محفوظة محليًا على الجهاز. لا يحتاج التطبيق إلى الإنترنت في العمليات اليومية.")) }
        item { CardForm {
            Text(localized("اللغة"),fontWeight=FontWeight.Bold)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(selected=language=="ar",onClick={onLanguage("ar")},label={Text(localized("عربي"))})
                FilterChip(selected=language=="en",onClick={onLanguage("en")},label={Text(localized("English"))})
            }
            Text(localized("حجم الخط"),fontWeight=FontWeight.Bold)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(selected=fontScale<=1.05f,onClick={onFontScale(1f)},label={Text(localized("عادي"))})
                FilterChip(selected=fontScale>1.05f,onClick={onFontScale(1.15f)},label={Text(localized("كبير"))})
            }
            Text(localized("المظهر"),fontWeight=FontWeight.Bold); Row(verticalAlignment=Alignment.CenterVertically, horizontalArrangement=Arrangement.SpaceBetween, modifier=Modifier.fillMaxWidth()) { Text(localized("الوضع الليلي")); Switch(checked=dark,onCheckedChange=onDark) }; Text(localized("اللون الأساسي")); Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) { listOf("blue" to "أزرق", "green" to "أخضر", "purple" to "بنفسجي", "orange" to "برتقالي").forEach { (key,label) -> FilterChip(selected=accent==key,onClick={onAccent(key)},label={Text(localized(label))}) } } } }
        item { CardForm { Text(localized("نسخة البيانات على Google Drive"),fontWeight=FontWeight.Bold);Text(localized("أنشئ ملف JSON واحفظه في Google Drive من نافذة أندرويد. عند الاستيراد اختر الملف من Drive ليتم تنزيله وقراءته داخل التطبيق."));Button(onClick=onBackup,enabled=!busy,modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.CloudUpload,null);Spacer(Modifier.width(8.dp));Text(localized("إنشاء ملف نسخة"))};OutlinedButton(onClick=onRestore,enabled=!busy,modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.CloudDownload,null);Spacer(Modifier.width(8.dp));Text(localized("اختيار ملف للاستيراد"))};if(busy)LinearProgressIndicator(Modifier.fillMaxWidth());if(status.isNotBlank())Text(status,color=Brand) } }
        item { Text(localized("الاستيراد يستبدل البيانات الحالية بعد تأكيدك، ويدعم ملفات النسخ القديمة بصيغة JSON."),color=Color(0xFF667085)) }
    }
}

@Composable private fun ReportsScreen(ops:List<OperationEntity>,month:String,onMonth:(String)->Unit,materials:List<MaterialEntity>,products:List<ProductEntity>,accounts:List<AccountEntity>) {
    val rows=ops.filter{it.date.startsWith(month)}
    val sales=rows.filter{it.kind=="sell"}.sumOf{it.total}; val cogs=rows.filter{it.kind=="sell"}.sumOf{it.cost}; val expenses=rows.filter{it.kind=="exp"}.sumOf{it.total}; val purchases=rows.filter{it.kind=="buy"}.sumOf{it.total}; val returns=rows.filter{it.kind=="ret"}.sumOf{it.total}; val profit=sales-cogs-expenses
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item{Text(localized("التقارير الشهرية"),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
        item{MonthField(month,onMonth)}
        item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MetricCard("المبيعات",sales,Modifier.weight(1f));MetricCard("مجمل الربح",sales-cogs,Modifier.weight(1f))}}
        item{Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){MetricCard("صافي الربح",profit,Modifier.weight(1f));MetricCard("المصروفات",expenses,Modifier.weight(1f))}}
        item{CardForm{Text(localized("ملخص الحركة"),fontWeight=FontWeight.Bold);ReportLine("المشتريات",purchases);ReportLine("مرتجعات الموردين",returns);ReportLine("تكلفة البضاعة المباعة",cogs);ReportLine("عدد العمليات",rows.size.toDouble());Divider();ReportLine("قيمة مخزون الخامات",materials.sumOf{it.quantity*it.unitCost});ReportLine("قيمة مخزون المنتجات",products.sumOf{it.quantity*it.unitCost});ReportLine("مستحقات العملاء",accounts.filter{it.balance>0}.sumOf{it.balance});ReportLine("مستحقات الموردين",-accounts.filter{it.balance<0}.sumOf{it.balance})}}
        item{Text(localized("المبيعات وصافي الربح – آخر 6 أشهر"),fontWeight=FontWeight.Bold)}
        item{SixMonthChart(ops,month)}
        item{Text(localized("تفاصيل العمليات"),fontWeight=FontWeight.Bold)}
        items(rows.sortedByDescending{it.date}.take(100)){op->ListItem(headlineContent={Text((if(op.kind=="debt") op.name else localized(operationName(op.kind)))+" • "+op.name)},supportingContent={Text("${op.date}${if(op.accountName.isNotBlank()) " • ${op.accountName}" else ""}")},trailingContent={Text(money(op.total))})}
        if(rows.isEmpty()) item{EmptyHint("لا توجد عمليات خلال الشهر المحدد.")}
    }
}

@Composable private fun ReportLine(label:String,value:Double){Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){Text(localized(label));Text(if(label=="عدد العمليات") value.toInt().toString() else money(value),fontWeight=FontWeight.SemiBold)}}

@Composable private fun SixMonthChart(ops:List<OperationEntity>,month:String){
    val months=remember(month){runCatching{val base=java.time.YearMonth.parse(month);(5 downTo 0).map{base.minusMonths(it.toLong()).toString()}}.getOrElse{listOf(month)}}
    val sales=months.map{k->ops.filter{it.date.startsWith(k)&&it.kind=="sell"}.sumOf{it.total}}
    val profits=months.map{k->ops.filter{it.date.startsWith(k)}.sumOf{when(it.kind){"sell"->it.total-it.cost;"exp"->-it.total;else->0.0}}}
    val max=(sales+profits.map{ kotlin.math.abs(it) }).maxOrNull()?.coerceAtLeast(1.0)?:1.0
    CardForm { Canvas(Modifier.fillMaxWidth().height(150.dp)) { val slot=size.width/months.size; months.indices.forEach{i-> val x=slot*i+slot/2; val h=(sales[i]/max*size.height*.85f).toFloat(); drawLine(Brand,Offset(x-7,size.height),Offset(x-7,size.height-h),strokeWidth=12f,cap=StrokeCap.Round); val ph=(kotlin.math.abs(profits[i])/max*size.height*.85f).toFloat(); drawLine(Color(0xFF15966B),Offset(x+8,size.height),Offset(x+8,size.height-ph),strokeWidth=8f,cap=StrokeCap.Round) } }; Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){Text(localized("■ المبيعات"),color=Brand);Text(localized("■ الربح/الخسارة"),color=Color(0xFF15966B))};Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){months.forEach{Text(it.takeLast(2),style=MaterialTheme.typography.labelSmall)}} }
}

@Composable private fun AccountStatementScreen(account:AccountEntity,ops:List<OperationEntity>,month:String,onMonth:(String)->Unit,onBack:()->Unit){
    val relevant=ops.filter{it.accountName==account.name||it.name==account.name}.sortedWith(compareBy<OperationEntity>{it.date}.thenBy{it.id})
    val opening=account.balance-relevant.sumOf{it.balanceDelta}
    var running=opening
    val balances=linkedMapOf<Long,Double>()
    relevant.forEach { running += it.balanceDelta; balances[it.id]=running }
    val monthOps=relevant.filter{it.date.startsWith(month)}.asReversed()
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        item{TextButton(onClick=onBack){Text(localized("← رجوع للحسابات"))};Text(account.name,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold);Text(localized(if(account.type=="c")"عميل" else "مورد"));if(account.phone.isNotBlank())Text(account.phone);MetricCard(if(account.balance>=0)"رصيد لنا عنده" else "رصيد له علينا",kotlin.math.abs(account.balance),Modifier.fillMaxWidth())}
        item{Text(localized("كشف الحساب"),fontWeight=FontWeight.Bold);MonthField(month,onMonth)}
        items(monthOps){op->ListItem(headlineContent={Text((if(op.kind=="debt") op.name else localized(operationName(op.kind)))+" • "+op.name)},supportingContent={Text("${op.date} • ${localized("الكمية")} ${qty(op.quantity)} • ${localized("المدفوع")} ${money(op.paid?:0.0)} • ${localized("الرصيد")} ${money(balances[op.id]?:0.0)}")},trailingContent={Text(money(op.total))})}
        if(monthOps.isEmpty())item{EmptyHint("لا توجد حركات لهذا الحساب خلال الشهر المحدد.")}
    }
}

@Composable private fun OperationForm(title:String,ops:List<OperationEntity>,month:String,onMonth:(String)->Unit,kinds:Set<String>,content:@Composable ColumnScope.()->Unit){
    val monthOps=ops.filter{it.kind in kinds && it.date.startsWith(month)}.sortedByDescending{it.date}
    Column(Modifier.fillMaxSize().padding(horizontal=16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Text(localized(title),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        CardForm(content)
        CardForm { Text(localized("حركة الشهر"),fontWeight=FontWeight.Bold); MonthField(month,onMonth); if(monthOps.isEmpty()) EmptyHint("لا توجد حركات خلال الشهر المحدد.") else monthOps.forEach { op -> ListItem(headlineContent={Text((if(op.kind=="debt") op.name else localized(operationName(op.kind)))+" • "+op.name)},supportingContent={Text("${op.date}${if(op.accountName.isNotBlank()) " • ${op.accountName}" else ""}")},trailingContent={Text(money(op.total))}) } }
    }
}
@Composable private fun CardForm(content:@Composable ColumnScope.()->Unit){ElevatedCard(Modifier.fillMaxWidth(),shape=RoundedCornerShape(18.dp)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp),content=content)}}
@Composable private fun NumberField(label:String,value:String,onChange:(String)->Unit,numeric:Boolean=true){
    OutlinedTextField(value,onChange,label={Text(localized(label))},modifier=Modifier.fillMaxWidth(),singleLine=true,
        keyboardOptions=KeyboardOptions(keyboardType=if(numeric) KeyboardType.Decimal else KeyboardType.Text))
}
@Composable private fun DateField(value:String,onChange:(String)->Unit){
    OutlinedTextField(value,onChange,label={Text(localized("التاريخ (YYYY-MM-DD)"))},modifier=Modifier.fillMaxWidth(),singleLine=true,
        keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun ItemPicker(label:String,options:List<String>,selected:String,onSelect:(String)->Unit){var expanded by remember{mutableStateOf(false)};ExposedDropdownMenuBox(expanded=expanded,onExpandedChange={expanded=it}){OutlinedTextField(selected,{onSelect(it)},label={Text(localized(label))},modifier=Modifier.menuAnchor().fillMaxWidth(),singleLine=true);ExposedDropdownMenu(expanded=expanded,onDismissRequest={expanded=false}){options.forEach{DropdownMenuItem(text={Text(it)},onClick={onSelect(it);expanded=false})}}}}
@Composable private fun AccountPicker(label:String,options:List<String>,selected:String,onSelect:(String)->Unit)=ItemPicker(label,options,selected,onSelect)
@Composable private fun EmptyHint(text:String){Text(localized(text),Modifier.fillMaxWidth().padding(18.dp),color=Color(0xFF667085))}
private fun operationName(k:String)=when(k){"buy"->"شراء خامة";"ret"->"مرتجع لمورد";"make"->"تصنيع";"sell"->"بيع";"exp"->"مصروف";"debt"->"حركة حساب";else->k}
private fun debtActionName(delta:Double)=if(delta<0) "تحصيل / رصيد افتتاحي مدين" else "سداد / رصيد افتتاحي دائن"
private fun money(v:Double)=String.format(Locale.US, "%,.2f ج.م", v)
private fun qty(v:Double)=String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')
