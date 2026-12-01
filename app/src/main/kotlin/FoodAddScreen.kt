package com.healthify.app.ui.food

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.healthify.app.Entitlements
import com.healthify.app.Feature
import com.healthify.app.data.db.FoodItemEntity
import com.healthify.app.data.db.MealEntryEntity
import com.healthify.app.data.db.UserEntity
import com.healthify.app.data.repository.AppRepository
import com.healthify.app.data.repository.LogRepository
import com.healthify.app.food.BarcodeScanner
import com.healthify.app.food.CustomFood
import com.healthify.app.food.FoodRepository
import com.healthify.app.food.FoodSearch
import com.healthify.app.food.OffResult
import com.healthify.app.logs.MealQuality
import com.healthify.app.logs.MealType
import com.healthify.app.nutrition.Portion
import com.healthify.app.sound.Sfx
import com.healthify.app.sound.Sounds
import com.healthify.app.ui.logs.MealLogDialog
import com.healthify.app.ui.snack.Snacks
import com.healthify.app.ui.theme.*
import com.healthify.app.units.Decimals
import com.healthify.app.units.Units
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// ═══════════════════════════════════════════════════════════════════════════
// VIEW MODEL
// ═══════════════════════════════════════════════════════════════════════════

/** A food about to be logged, with how it was logged last time, if it was. */
data class Picked(val food: FoodItemEntity, val last: MealEntryEntity?)

class FoodAddViewModel(
    private val foodRepo: FoodRepository,
    private val logRepo: LogRepository,
    repo: AppRepository,
    val date: String,
) : ViewModel() {

    val user: StateFlow<UserEntity?> = repo.getUser()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Meals and foods logged before, each once, as they were last logged. */
    val recent: StateFlow<List<MealEntryEntity>?> = logRepo.recentMealsFlow()
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    var query by mutableStateOf("")
        private set
    var searching by mutableStateOf(false)
        private set
    /** The query the online results below belong to; null until searched. */
    var searchedFor by mutableStateOf<String?>(null)
        private set
    /** Saved foods matching [query], looked up as it's typed. */
    var local by mutableStateOf<List<FoodItemEntity>>(emptyList())
        private set
    var remote by mutableStateOf<OffResult<List<FoodItemEntity>>?>(null)
        private set
    /** A food picked or scanned: opens the amount sheet. */
    var picked by mutableStateOf<Picked?>(null)
    /** A meal without a food behind it, to log again with changes. */
    var quick by mutableStateOf<MealEntryEntity?>(null)
    /** A barcode Open Food Facts doesn't know: offer to add it by hand. */
    var unknownBarcode by mutableStateOf<String?>(null)
    var notice by mutableStateOf<String?>(null)
    var lookingUp by mutableStateOf(false)
        private set
    /** Logged since this screen opened. */
    var added by mutableIntStateOf(0)
        private set

    private var typing: Job? = null

    fun type(text: String) {
        query = text.take(80)
        typing?.cancel()
        // Results for other words would sit under the new ones.
        if (query.trim() != searchedFor) { searchedFor = null; remote = null }
        typing = viewModelScope.launch {
            delay(TYPING_PAUSE_MS)
            local = if (query.trim().length < 2) emptyList() else foodRepo.searchLocal(query)
        }
    }

    /**
     * Runs on the keyboard's Search action / button only — never per
     * keystroke. Typed digits are a barcode.
     */
    fun search() {
        val q = query.trim()
        if (q.length < 2 || searching) return
        FoodSearch.barcode(q)?.let { onBarcode(it); return }
        searching = true
        viewModelScope.launch {
            local = foodRepo.searchLocal(q)
            remote = foodRepo.searchRemote(q)
            searchedFor = q
            searching = false
        }
    }

    fun clearSearch() {
        typing?.cancel()
        query = ""; searchedFor = null; local = emptyList(); remote = null
    }

    fun onBarcode(code: String) {
        lookingUp = true
        viewModelScope.launch {
            when (val r = foodRepo.lookupBarcode(code)) {
                is OffResult.Ok       -> pick(r.value)
                OffResult.NotFound    -> unknownBarcode = code
                is OffResult.Busy     -> notice = "Too many lookups in a minute — try again in ${r.retryInSec} s."
                OffResult.Offline     -> notice = "You're offline. Scanned foods you've logged before still work."
                is OffResult.Failed   -> notice = "Couldn't look that barcode up (${r.message})."
            }
            lookingUp = false
        }
    }

    /** Opens the amount sheet, starting from the amount and quality used last time. */
    fun pick(food: FoodItemEntity) = viewModelScope.launch {
        // A search result may be a food that's already saved under its barcode.
        val knownId = if (food.id != 0L) food.id else food.barcode?.let { foodRepo.byBarcode(it) }?.id ?: 0L
        picked = Picked(food, if (knownId == 0L) null else logRepo.lastMealOf(knownId))
    }

    /** Opens a recent meal to log again with changes. */
    fun open(meal: MealEntryEntity) = viewModelScope.launch {
        val food = meal.foodItemId?.let { foodRepo.byId(it) }
        if (food != null) picked = Picked(food, meal) else quick = meal
    }

    /** Logs a recent meal again exactly as it was. */
    fun repeat(meal: MealEntryEntity, type: MealType) = viewModelScope.launch {
        val saved = logRepo.repeatMeal(meal, type, date)
        meal.foodItemId?.let { foodRepo.markUsed(it) }
        logged(saved)
    }

    fun createCustom(food: CustomFood, barcode: String?) = viewModelScope.launch {
        unknownBarcode = null
        picked = Picked(foodRepo.createCustom(food, barcode), null)
    }

    fun updateCustom(food: FoodItemEntity, edit: CustomFood) = viewModelScope.launch {
        picked = Picked(foodRepo.updateCustom(food, edit), picked?.last)
    }

    fun deleteCustom(food: FoodItemEntity) = viewModelScope.launch {
        picked = null
        foodRepo.deleteCustom(food)
        local = local.filterNot { it.id == food.id }
        Snacks.show("${food.name} deleted", "🗑️")
    }

    fun logFood(food: FoodItemEntity, grams: Float, type: MealType, quality: MealQuality, onDone: () -> Unit) =
        viewModelScope.launch {
            // Search results aren't stored until picked; refreshes a cached copy too.
            val stored = if (food.id == 0L || food.source == FoodItemEntity.SOURCE_OFF) foodRepo.save(food) else food
            val base = MealEntryEntity(date = date, mealType = type.key, quality = quality.key, name = stored.name,
                loggedAt = logRepo.mealTime(type, date))
            val saved = logRepo.saveMeal(Portion.mealFrom(stored, grams, base))
            foodRepo.markUsed(stored.id)
            logged(saved)
            onDone()
        }

    fun quickLog(type: MealType, name: String, quality: MealQuality, onDone: () -> Unit) = viewModelScope.launch {
        logged(logRepo.saveMeal(null, type, name, quality, date))
        onDone()
    }

    private fun logged(meal: MealEntryEntity) {
        added++
        Snacks.undo("Added to ${MealType.of(meal.mealType).label.lowercase()}", MealType.of(meal.mealType).emoji) {
            logRepo.deleteMeal(meal)
            added = (added - 1).coerceAtLeast(0)
        }
    }

    class Factory(
        private val foodRepo: FoodRepository,
        private val logRepo: LogRepository,
        private val repo: AppRepository,
        private val date: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>) =
            FoodAddViewModel(foodRepo, logRepo, repo, date) as T
    }

    private companion object {
        const val TYPING_PAUSE_MS = 160L
    }
}

// ═══════════════════════════════════════════════════════════════════════════
// SCREEN
// ═══════════════════════════════════════════════════════════════════════════

/** Log again, search, scan or quick-log into one meal slot of [vm]'s date. */
@Composable
fun FoodAddScreen(vm: FoodAddViewModel, mealType: MealType, dateLabel: String, onDone: () -> Unit) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val haptics = rememberHaptics()
    val user by vm.user.collectAsState()
    val recent by vm.recent.collectAsState()
    val counting = user?.countCalories == true
    var showQuick by remember { mutableStateOf(false) }
    var showCustom by remember { mutableStateOf(false) }
    var showManualBarcode by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<FoodItemEntity?>(null) }

    fun scan() {
        BarcodeScanner.scan(context) { outcome ->
            when (outcome) {
                is BarcodeScanner.Outcome.Scanned -> vm.onBarcode(outcome.code)
                BarcodeScanner.Outcome.Cancelled  -> Unit
                BarcodeScanner.Outcome.Unavailable -> showManualBarcode = true
            }
        }
    }

    Scaffold(
        topBar = {
            TabHeader("Add to ${mealType.label.lowercase()}", kicker = dateLabel, onBack = onDone) {
                if (Entitlements.has(Feature.BARCODE_SCAN)) {
                    GlassIconButton(Icons.Rounded.QrCodeScanner, "Scan a barcode", { scan() }, tint = Gold)
                }
            }
        },
        bottomBar = {
            if (vm.added > 0) Box(Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
                GlowButton("Done · ${vm.added} added", onDone, accent = Gold, height = 54.dp)
            }
        },
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0)
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            OutlinedTextField(
                value = vm.query,
                onValueChange = vm::type,
                placeholder = { Text("Food or barcode, e.g. greek yogurt", color = TextDim) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextMuted) },
                trailingIcon = {
                    if (vm.query.isNotEmpty()) IconButton(onClick = { vm.clearSearch() }) {
                        Icon(Icons.Rounded.Close, "Clear search", tint = TextMuted)
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search() }),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = glassFieldColors(Gold)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlowButton(
                    text = if (vm.searching) "Searching…" else "Search",
                    onClick = { focus.clearFocus(); vm.search() },
                    modifier = Modifier.weight(1f),
                    accent = Gold,
                    enabled = vm.query.trim().length >= 2 && !vm.searching,
                    height = 48.dp
                )
                GhostButton("Quick log", { showQuick = true }, Modifier.weight(1f), height = 48.dp)
            }

            vm.notice?.let { NoticeCard(it) { vm.notice = null } }
            if (vm.lookingUp) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Gold, trackColor = Color.White.copy(alpha = 0.08f))

            // What was logged before comes first and filters as you type;
            // saved foods that haven't been logged lately follow.
            val matches = remember(recent, vm.query) { FoodSearch.matching(recent.orEmpty(), vm.query) }
            val shownFoods = matches.mapNotNull { it.foodItemId }.toSet()
            val saved = vm.local.filter { it.id !in shownFoods }
            val typing = vm.query.trim().length >= 2

            if (!typing || matches.isNotEmpty() || saved.isNotEmpty()) SectionTitle(if (typing) "Your foods" else "Log again")
            if (!typing && recent?.isEmpty() == true) Text(
                "Search or scan a barcode. What you log shows up here, to log again in one tap.",
                style = MaterialTheme.typography.bodyMedium, color = TextMuted
            )
            matches.take(if (typing) 8 else 20).forEach { meal ->
                RecentRow(
                    meal, counting,
                    onOpen = { focus.clearFocus(); vm.open(meal) },
                    onAdd = { haptics.confirm(); Sounds.play(Sfx.POP); vm.repeat(meal, mealType) }
                )
            }
            saved.take(8).forEach { food -> FoodRow(food, counting) { focus.clearFocus(); vm.pick(food) } }

            if (typing && vm.searchedFor == null && !vm.searching) Text(
                if (FoodSearch.barcode(vm.query) != null) "Press Search to look this barcode up."
                else "Press Search to look in Open Food Facts.",
                style = MaterialTheme.typography.bodySmall, color = TextDim
            )
            if (vm.searchedFor != null) {
                SectionTitle("Open Food Facts")
                when (val r = vm.remote) {
                    is OffResult.Ok -> {
                        if (r.value.isEmpty()) Text("No matches. Try fewer words, or add it yourself.",
                            style = MaterialTheme.typography.bodyMedium, color = TextMuted)
                        r.value.forEach { FoodRow(it, counting) { vm.pick(it) } }
                    }
                    is OffResult.Busy -> NoticeCard(
                        "Search is paused for ${r.retryInSec} s. The food database is free and shared, " +
                            "so the app keeps its searches gentle."
                    )
                    OffResult.Offline -> NoticeCard("You're offline. Only foods you've saved are searchable right now.")
                    is OffResult.Failed -> NoticeCard("Search didn't work (${r.message}). Try again in a moment.")
                    OffResult.NotFound, null -> Unit
                }
            }

            TextButton(onClick = { showCustom = true }, modifier = Modifier.fillMaxWidth()) {
                Text("Can't find it? Add your own food", color = Gold)
            }
            Text(
                "Food data from Open Food Facts, available under the Open Database License (ODbL).",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
        }
    }

    vm.picked?.let { p ->
        // Keyed on the food, so editing it refreshes the amount sheet's numbers.
        key(p.food) {
            FoodAmountDialog(
                food = p.food,
                initialType = mealType,
                counting = counting,
                imperial = user?.unitSystem == "imperial",
                last = p.last,
                onSave = { type, grams, quality, more ->
                    vm.logFood(p.food, grams, type, quality) { vm.picked = null; if (!more) onDone() }
                },
                onEdit = if (p.food.source == FoodItemEntity.SOURCE_CUSTOM) ({ editing = p.food }) else null,
                onDismiss = { vm.picked = null }
            )
        }
    }
    vm.unknownBarcode?.let { code ->
        CustomFoodDialog(
            title = "Not in the database yet",
            message = "Barcode $code isn't in Open Food Facts. Add it once and it's here next time.",
            askCalories = counting,
            onSave = { vm.createCustom(it, code) },
            onDismiss = { vm.unknownBarcode = null }
        )
    }
    if (showCustom) {
        CustomFoodDialog(
            title = "Add your own food",
            message = null,
            askCalories = counting,
            initialName = vm.query.trim().takeIf { FoodSearch.barcode(it) == null }.orEmpty(),
            onSave = { showCustom = false; vm.createCustom(it, null) },
            onDismiss = { showCustom = false }
        )
    }
    editing?.let { food ->
        CustomFoodDialog(
            title = "Edit your food",
            message = "Meals you've already logged keep the numbers they were logged with.",
            askCalories = counting,
            initial = food,
            onSave = { editing = null; vm.updateCustom(food, it) },
            onDelete = { editing = null; vm.deleteCustom(food) },
            onDismiss = { editing = null }
        )
    }
    if (showQuick) {
        MealLogDialog(
            existing = null,
            initialType = mealType,
            onSave = { type, name, quality, _, _ -> showQuick = false; vm.quickLog(type, name, quality, onDone) },
            onDelete = null,
            onDismiss = { showQuick = false }
        )
    }
    vm.quick?.let { meal ->
        MealLogDialog(
            existing = null,
            initialType = mealType,
            initialName = meal.name,
            initialQuality = MealQuality.of(meal.quality),
            onSave = { type, name, quality, _, _ -> vm.quick = null; vm.quickLog(type, name, quality, onDone) },
            onDelete = null,
            onDismiss = { vm.quick = null }
        )
    }
    if (showManualBarcode) {
        ManualBarcodeDialog(
            onSubmit = { showManualBarcode = false; vm.onBarcode(it) },
            onDismiss = { showManualBarcode = false }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = TextMuted,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp))
}

@Composable
private fun NoticeCard(text: String, onDismiss: (() -> Unit)? = null) {
    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), tint = Amber) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = TextPrimary, modifier = Modifier.weight(1f))
            if (onDismiss != null) IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Dismiss", tint = TextMuted) }
        }
    }
}

/** Something logged before: the row opens it to change the amount, "+" logs it as it was. */
@Composable
private fun RecentRow(meal: MealEntryEntity, counting: Boolean, onOpen: () -> Unit, onAdd: () -> Unit) {
    val q = MealQuality.of(meal.quality)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GlassFillBottom)
            .clickable(onClickLabel = "Change and log ${meal.name}", onClick = onOpen)
            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(meal.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(
                    q?.let { "${it.emoji} ${it.label}" },
                    meal.grams?.let { "${it.roundToInt()} g" },
                    meal.kcal?.takeIf { counting }?.let { "${it.roundToInt()} kcal" },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        NutriScoreBadge(meal.nutriScore)
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClickLabel = "Log ${meal.name} again", role = Role.Button, onClick = onAdd),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(34.dp).clip(CircleShape).background(Gold.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Add, "Log ${meal.name} again", tint = Gold, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun FoodRow(food: FoodItemEntity, counting: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(GlassFillBottom)
            .clickable(onClickLabel = "Log ${food.name}", onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(food.name, style = MaterialTheme.typography.bodyMedium, color = TextPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(food.brand, "Your food".takeIf { food.source == FoodItemEntity.SOURCE_CUSTOM })
            if (sub.isNotEmpty()) Text(sub.joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                color = TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (counting && food.kcal100 != null) {
            Text("${food.kcal100.roundToInt()} kcal/100g", style = MaterialTheme.typography.labelMedium, color = TextMuted)
            Spacer(Modifier.width(10.dp))
        }
        NutriScoreBadge(food.nutriScore)
    }
}

/** Official Nutri-Score colours; nothing drawn when the grade is unknown. */
@Composable
fun NutriScoreBadge(grade: String?, modifier: Modifier = Modifier) {
    val color = when (grade) {
        "a" -> Color(0xFF038141); "b" -> Color(0xFF85BB2F); "c" -> Color(0xFFFECB02)
        "d" -> Color(0xFFEE8100); "e" -> Color(0xFFE63E11); else -> return
    }
    Box(
        modifier.size(26.dp).clip(RoundedCornerShape(7.dp)).background(color),
        contentAlignment = Alignment.Center
    ) {
        Text(grade.uppercase(), color = if (grade == "c") Color(0xFF1A1A1A) else Color.White,
            fontSize = 14.sp, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun ManualBarcodeDialog(onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf("") }
    GlassDialog(onDismiss = onDismiss, accent = Gold) {
        Text("TYPE THE BARCODE", style = MaterialTheme.typography.labelSmall, color = Gold)
        Spacer(Modifier.height(4.dp))
        Text("Scanner isn't available", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        Spacer(Modifier.height(8.dp))
        Text("It needs Google Play services and a camera. You can type the numbers under the bars instead.",
            style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = code,
            onValueChange = { code = it.filter(Char::isDigit).take(14) },
            placeholder = { Text("e.g. 3017620422003", color = TextDim) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = glassFieldColors(Gold)
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton("Look up", { onSubmit(code) }, Modifier.weight(1f), accent = Gold,
                enabled = code.length >= 8, height = 52.dp)
        }
    }
}

/**
 * Adds or edits a food of the user's own. Calories and macros are asked only
 * when they count calories, and all of them are optional.
 */
@Composable
private fun CustomFoodDialog(
    title: String,
    message: String?,
    askCalories: Boolean,
    onSave: (CustomFood) -> Unit,
    onDismiss: () -> Unit,
    initial: FoodItemEntity? = null,
    initialName: String = "",
    onDelete: (() -> Unit)? = null,
) {
    fun shown(v: Float?) = v?.let { Units.plain(it, 1) }.orEmpty()
    var name by remember { mutableStateOf(initial?.name ?: initialName.replaceFirstChar { it.uppercase() }) }
    var kcal by remember { mutableStateOf(shown(initial?.kcal100)) }
    var protein by remember { mutableStateOf(shown(initial?.protein100)) }
    var carbs by remember { mutableStateOf(shown(initial?.carbs100)) }
    var fat by remember { mutableStateOf(shown(initial?.fat100)) }
    var askDelete by remember { mutableStateOf(false) }
    GlassDialog(onDismiss = onDismiss, accent = Gold) {
        Text("YOUR FOOD", style = MaterialTheme.typography.labelSmall, color = Gold)
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
        if (message != null) {
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium, color = TextMuted)
        }
        Spacer(Modifier.height(16.dp))
        FieldLabel("Name")
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(60) },
            placeholder = { Text("e.g. Grandma's lentil soup", color = TextDim) },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            shape = RoundedCornerShape(16.dp), colors = glassFieldColors(Gold)
        )
        if (askCalories) {
            Spacer(Modifier.height(12.dp))
            FieldLabel("Per 100 g, if you know them")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NutrientField("Calories", kcal, "kcal", Modifier.weight(1f)) { kcal = it }
                NutrientField("Protein", protein, "g", Modifier.weight(1f)) { protein = it }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NutrientField("Carbs", carbs, "g", Modifier.weight(1f)) { carbs = it }
                NutrientField("Fat", fat, "g", Modifier.weight(1f)) { fat = it }
            }
        }
        Spacer(Modifier.height(20.dp))
        if (onDelete != null) {
            GhostButton("Delete this food", { askDelete = true }, color = Coral)
            Spacer(Modifier.height(10.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GhostButton("Cancel", onDismiss, Modifier.weight(1f))
            GlowButton(
                if (initial == null) "Next" else "Save",
                {
                    // Fields that weren't shown keep what the food already has.
                    onSave(
                        if (askCalories) CustomFood.of(name, kcal, protein, carbs, fat)
                        else CustomFood(name.trim(), initial?.kcal100, initial?.protein100, initial?.carbs100, initial?.fat100)
                    )
                },
                Modifier.weight(1f), accent = Gold, enabled = name.isNotBlank(), height = 52.dp
            )
        }
    }
    if (askDelete && onDelete != null) ConfirmDialog(
        emoji = "🗑️", title = "Delete this food?",
        message = "It won't come up in search any more. Meals you've logged with it stay as they are.",
        confirmLabel = "Delete", onConfirm = { askDelete = false; onDelete() }, onDismiss = { askDelete = false }
    )
}

@Composable
private fun NutrientField(label: String, value: String, unit: String, modifier: Modifier, onChange: (String) -> Unit) {
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = TextMuted, modifier = Modifier.padding(bottom = 6.dp))
        OutlinedTextField(
            value = value, onValueChange = { onChange(Decimals.clean(it, 5)) },
            singleLine = true, suffix = { Text(unit, color = TextMuted) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            colors = glassFieldColors(Gold)
        )
    }
}
