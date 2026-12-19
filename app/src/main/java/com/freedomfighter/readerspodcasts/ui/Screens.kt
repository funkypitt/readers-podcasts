package com.freedomfighter.readerspodcasts.ui

import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.freedomfighter.readerspodcasts.net.Catalogue
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.freedomfighter.readers.speech.share.ModelFiles
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.freedomfighter.readerspodcasts.App
import com.freedomfighter.readerspodcasts.MainActivity
import com.freedomfighter.readerspodcasts.R
import com.freedomfighter.readerspodcasts.data.Episode
import com.freedomfighter.readerspodcasts.data.Exports
import com.freedomfighter.readerspodcasts.data.Feed
import com.freedomfighter.readerspodcasts.data.FontChoice
import com.freedomfighter.readerspodcasts.data.Chapters
import com.freedomfighter.readerspodcasts.data.Kind
import com.freedomfighter.readerspodcasts.net.Extractor
import com.freedomfighter.readerspodcasts.data.Palettes
import com.freedomfighter.readerspodcasts.data.Prefs
import com.freedomfighter.readerspodcasts.data.withoutShort
import com.freedomfighter.readerspodcasts.data.Seasons
import com.freedomfighter.readerspodcasts.data.feedLanguage
import com.freedomfighter.readerspodcasts.data.languageChoices
import com.freedomfighter.readerspodcasts.data.State
import com.freedomfighter.readerspodcasts.data.TextSize
import com.freedomfighter.readerspodcasts.data.clock
import com.freedomfighter.readerspodcasts.data.spoken
import com.freedomfighter.readerspodcasts.net.DownloadService
import com.freedomfighter.readerspodcasts.net.Refresher
import com.freedomfighter.readerspodcasts.TranscribeService
import com.freedomfighter.readers.speech.translate.TranslateModel
import com.freedomfighter.readers.speech.whisper.Models

sealed class Screen {
    data object Home : Screen()
    data object Search : Screen()

    /** Adding a podcast: by its address — [initial], the clipboard's if it holds one — or by its name. */
    data class Add(val initial: String = "") : Screen()

    /** A podcast found by its name, shown before one subscribes to it. */
    data class Preview(val found: Catalogue.Found) : Screen()

    /**
     * The player, for [id] — the episode one tapped, which is not always the one the audio
     * session holds. Showing what was playing instead of what was asked for was baffling:
     * tapping a YouTube episode that had yet to come down opened someone else's podcast.
     */
    data class Player(val id: String? = null) : Screen()

    /** What was said, read while it is said. */
    data class Text(val id: String) : Screen()

    /** What was said, read as a text: paragraphs, and nothing of the sound. */
    data class Read(val id: String) : Screen()
    data object Settings : Screen()

    /** One channel's own settings: what to download by itself, what to leave out of its episodes. */
    data class Channel(val id: String) : Screen()
}

class Nav {
    /** What was being searched for, so that coming back from an episode finds the results again. */
    var searchQuery by mutableStateOf("")
    /** Where each list of the home screen was left: a hundred and forty channels are not scrolled twice. */
    private val lists = HashMap<String, androidx.compose.foundation.lazy.LazyListState>()
    fun listState(view: String) = lists.getOrPut(view) { androidx.compose.foundation.lazy.LazyListState() }
    /** The seasons shown open in each channel that has seasons, for as long as the app is up. */
    val openSeasons = androidx.compose.runtime.mutableStateMapOf<String, Set<Int>>()

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val current: Screen get() = stack.last()
    fun push(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.size - 1) }
    fun home() { while (stack.size > 1) stack.removeAt(stack.size - 1) }
}

const val STAR = "★"

fun speedLabel(f: Float): String = (if (f == f.toInt().toFloat()) f.toInt().toString() else f.toString()) + "×"

/** The name of one of the three standing views. */
@Composable
fun viewLabel(view: String): String = stringResource(
    when (view) {
        Prefs.VIEW_EPISODES -> R.string.view_episodes
        Prefs.VIEW_FAVOURITES -> R.string.view_favourites
        Prefs.VIEW_DOWNLOADED -> R.string.view_downloaded
        else -> R.string.view_channels
    }
)

/** A hairline, [fraction] of it in the foreground colour. */
@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier) {
    val colors = LocalColors.current
    Canvas(modifier.fillMaxWidth().height(3.dp)) {
        drawRect(colors.rule, topLeft = Offset(0f, size.height / 3), size = Size(size.width, size.height / 3))
        drawRect(colors.fg, size = Size(size.width * fraction, size.height))
    }
}

// ---------------------------------------------------------------------------------------------
// The row of an episode. The kit's TextRow keeps titles to one line, which suits a file name and
// not a podcast title: here the title may take two, and the line underneath says where it stands.
// Everything else — paddings, sizes, the inverted state — is the kit's.
// ---------------------------------------------------------------------------------------------

@Composable
fun EpisodeRow(
    episode: Episode,
    app: App,
    activity: MainActivity,
    inverted: Boolean = false,
    /** Say which channel it comes from — in a list that mixes them, nothing else says so. */
    withFeed: Boolean = false,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val colors = LocalColors.current
    val tiles = colors.tiles
    val fg = if (inverted) colors.onAccent else colors.fg
    val dim = if (inverted) colors.onAccent.copy(alpha = 0.6f) else colors.dim
    // With a colour theme the row is a card: the playing one keeps the accent, the others sit
    // on the tile colour and show the press colour under the finger.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        inverted -> colors.accent
        tiles && pressed -> colors.press
        tiles -> colors.tile
        else -> Color.Transparent
    }
    Column(
        Modifier
            .fillMaxWidth()
            .tileCard(bg)
            .background(bg)
            .pressable(onClick = onClick, onLongPress = onLongPress, interaction = interaction)
            .padding(horizontal = if (tiles) rowPadH - tileGap else rowPadH, vertical = rowPadV * 0.7f)
    ) {
        T(episode.title, color = fg, maxLines = 2)
        val status = episodeStatus(episode, app, activity, withFeed)
        if (status.isNotBlank()) Small(status, color = dim, maxLines = 1)
    }
}

/**
 * The line under a title, in one breath: the star if it has one, the channel when the list mixes
 * them, when it came out, and the one thing worth knowing about it right now.
 */
@Composable
fun episodeStatus(episode: Episode, app: App, activity: MainActivity, withFeed: Boolean = false): String {
    val context = LocalContext.current
    val live = DownloadService.Live
    val playing = activity.ui.mediaId == episode.id
    val position = if (playing) activity.ui.positionMs else episode.positionMs
    val duration = if (playing && activity.ui.durationMs > 0) activity.ui.durationMs else episode.durationMs

    val star = if (episode.starred) STAR else ""
    val channel = if (withFeed) app.store.feed(episode.feedId)?.title.orEmpty() else ""
    val when_ = relativeDate(context, episode.published)
    val length = if (duration > 0) spoken(context, duration) else ""
    val state = when {
        live.id == episode.id && live.phase.isNotBlank() -> live.phase
        live.id == episode.id -> stringResource(R.string.downloading, live.percent)
        episode.id in live.waiting -> stringResource(R.string.download_waiting)
        live.errorId == episode.id && live.error.isNotBlank() -> live.error
        episode.state == State.PLAYED -> stringResource(R.string.played)
        position > 0 && duration > 0 -> stringResource(R.string.left_to_hear, spoken(context, duration - position))
        position > 0 -> stringResource(R.string.begun)
        episode.downloaded -> stringResource(R.string.on_the_phone)
        else -> ""
    }
    // One line, and it has to fit: the length is what one reads when there is nothing else to
    // say about the episode. As soon as there is — it is coming down, it is here, it was begun —
    // that is the useful thing, and a line that tried to hold both ended in an ellipsis.
    return listOf(star, channel, when_, state.ifBlank { length }).filter { it.isNotBlank() }.joinToString(" · ")
}

/** Everything one can do with an episode: from a long press, or ⋯ in the player. */
@Composable
fun EpisodeMenu(episode: Episode, app: App, activity: MainActivity, nav: Nav, onDismiss: () -> Unit, inPlayer: Boolean = false) {
    val live = DownloadService.Live
    val busy = live.busy(episode.id)
    TextMenu(episode.title, buildList {
        if (!inPlayer) add(MenuItem(stringResource(R.string.play)) { activity.open(episode, nav); activity.play(episode) })
        when {
            busy -> add(MenuItem(stringResource(R.string.stop_download)) { activity.cancelDownload(episode) })
            episode.downloaded -> add(MenuItem(stringResource(R.string.remove_from_phone), secondary = stringResource(R.string.kept_in_list)) { activity.deleteFile(episode) })
            else -> add(MenuItem(stringResource(R.string.download)) { activity.download(episode) })
        }
        add(MenuItem(stringResource(if (episode.starred) R.string.unstar else R.string.star)) { activity.star(episode, !episode.starred) })
        if (episode.state == State.PLAYED) add(MenuItem(stringResource(R.string.mark_unplayed)) { activity.markPlayed(episode, false) })
        else add(MenuItem(stringResource(R.string.mark_played)) { activity.markPlayed(episode, true) })
        add(MenuItem(stringResource(R.string.share_episode)) { activity.share(episode) })
        // Not when one is already reading that channel: the row would lead where one stands.
        val current = app.prefs.settings.value.view
        app.store.feed(episode.feedId)?.takeIf { it.id != current }?.let { feed ->
            add(MenuItem(stringResource(R.string.go_to_feed), secondary = feed.title) {
                app.prefs.setView(feed.id); nav.home()
            })
        }
        if (inPlayer) add(MenuItem(stringResource(R.string.stop)) { activity.stopPlayback(); nav.pop() })
    }, onDismiss = onDismiss)
}

/** What a channel offers on a long press. */
@Composable
fun FeedMenu(feed: Feed, app: App, activity: MainActivity, nav: Nav, onDismiss: () -> Unit) {
    TextMenu(feed.title, listOf(
        MenuItem(stringResource(R.string.refresh)) { activity.refreshOne(feed.id) },
        MenuItem(stringResource(R.string.channel_settings)) { nav.push(Screen.Channel(feed.id)) },
        MenuItem(
            if (feed.autoDownload) stringResource(R.string.auto_download_on) else stringResource(R.string.auto_download_off),
            secondary = stringResource(R.string.auto_download),
        ) { app.store.updateFeed(feed.id) { it.copy(autoDownload = !it.autoDownload) } },
        MenuItem(stringResource(R.string.unsubscribe), secondary = feed.url) { activity.unsubscribe(feed.id) },
    ), onDismiss = onDismiss)
}

/** The heading of a season: a touch opens it or folds it away. */
@Composable
fun SeasonRow(shelf: Seasons.Shelf, open: Boolean, onClick: () -> Unit) {
    val count = shelf.episodes.size
    val unheard = shelf.episodes.count { it.state != State.PLAYED }
    val name = if (shelf.season <= 0) stringResource(R.string.season_none)
    else stringResource(R.string.season_n, shelf.season) + if (shelf.name.isNotBlank()) " · ${shelf.name}" else ""
    TextRow(
        (if (open) "▾ " else "▸ ") + name,
        secondary = listOf(
            pluralStringResource(R.plurals.episodes_n, count, count),
            if (unheard in 1 until count) stringResource(R.string.unheard_n, unheard) else "",
        ).filter { it.isNotBlank() }.joinToString(" · "),
        onClick = onClick,
    )
}

/** The row of a channel: when it last published, and how many are unheard. */
@Composable
fun FeedRow(feed: Feed, app: App, latest: Long, unheard: Int, onClick: () -> Unit, onLongPress: () -> Unit) {
    val second = listOf(
        if (feed.lastError.isNotBlank()) feed.lastError else relativeDate(LocalContext.current, latest),
        if (unheard > 0) "$unheard" else "",
    ).filter { it.isNotBlank() }.joinToString(" · ")
    Box(Modifier.fillMaxWidth().pressable(onClick = onClick, onLongPress = onLongPress)) {
        TextRow(feed.title, secondary = second.ifBlank { null })
    }
}

/** An address worth offering, or "" — the clipboard usually holds something else entirely. */
fun clipboardUrl(text: String?): String {
    val s = text?.trim().orEmpty()
    val looksRight = s.length in 8..2000 && ' ' !in s &&
        listOf("http://", "https://", "feed://", "podcast://", "pcast://").any { s.startsWith(it, true) }
    return if (looksRight) s else ""
}

/**
 * Pull the list down to refresh. Compose has no such thing outside Material, and Material would
 * bring a spinning wheel into an app that has no icons: here what follows the finger is a line
 * of text, and the list itself stays where it was until the finger is lifted.
 */
@Composable
fun PullToRefresh(
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    val density = LocalDensity.current
    val threshold = with(density) { 64.dp.toPx() }
    var pull by remember { mutableFloatStateOf(0f) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                // Scrolling back up takes the pull away first, so the list does not jump.
                if (source == NestedScrollSource.Drag && available.y < 0f && pull > 0f) {
                    val used = minOf(pull, -available.y)
                    pull -= used
                    return Offset(0f, -used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.Drag && available.y > 0f) {
                    pull = (pull + available.y * 0.6f).coerceAtMost(threshold * 2f)
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull >= threshold) onRefresh()
                pull = 0f
                return Velocity.Zero
            }
        }
    }
    Column(modifier) {
        if (pull > 0f) {
            Box(
                Modifier.fillMaxWidth().height(with(density) { pull.toDp() }),
                contentAlignment = Alignment.Center,
            ) {
                Small(
                    stringResource(if (pull >= threshold) R.string.release_to_refresh else R.string.pull_to_refresh),
                    maxLines = 1, align = TextAlign.Center,
                )
            }
        }
        content(Modifier.nestedScroll(connection))
    }
}

// ---------------------------------------------------------------------------------------------
// Home: one list at a time — the channels, the episodes, the favourites, or a single channel.
// The title says which and opens the choice; ↻ and + sit beside ⋯; pulling the list down
// refreshes, with a line of text where other apps spin a wheel.
// ---------------------------------------------------------------------------------------------

@Composable
fun HomeScreen(nav: Nav, app: App, activity: MainActivity) {
    val colors = LocalColors.current
    val settings by app.prefs.settings.collectAsState()
    val feeds by app.store.feeds.collectAsState()
    val all by app.store.episodes.collectAsState()
    val clipboard = LocalClipboardManager.current
    var menu by remember { mutableStateOf(false) }
    var views by remember { mutableStateOf(false) }
    var rowMenu by remember { mutableStateOf<String?>(null) }
    var feedMenu by remember { mutableStateOf<String?>(null) }

    // Whatever is stored, the screen shows something: a feed that is gone, or a name from a
    // version that knew other lists, falls back to the channels rather than to an empty page.
    val feed = feeds.firstOrNull { it.id == settings.view }
    val view = Prefs.viewOrChannels(settings.view, feed != null)
    // `all` and `feeds` are read above so that Compose knows these lists depend on them: the
    // store's queries read the same state, and a download finishing has to redraw its row.
    val episodes = remember(view, all, feeds, settings.hideShort) {
        when {
            feed != null -> app.store.episodesOf(feed.id).withoutShort(settings.hideShort)
            view == Prefs.VIEW_FAVOURITES -> app.store.favourites()
            view == Prefs.VIEW_DOWNLOADED -> app.store.downloaded()
            view == Prefs.VIEW_EPISODES -> app.store.recent().withoutShort(settings.hideShort)
            else -> emptyList()
        }
    }
    val channels = remember(all, feeds) { app.store.channels() }
    // A channel cut into seasons shows them as headings; a serial without seasons is simply
    // listed from its first episode on.
    val shelves = remember(episodes, feed?.serial) {
        if (feed != null) Seasons.shelves(episodes, feed.serial) else emptyList()
    }
    val listed = remember(episodes, feed?.serial) {
        if (feed != null && feed.serial) Seasons.inOrder(episodes, true) else episodes
    }
    val showingChannels = feed == null && view == Prefs.VIEW_CHANNELS

    // Back from inside a channel returns to the channels, not out of the app.
    BackHandler(enabled = feed != null) { app.prefs.setView(Prefs.VIEW_CHANNELS) }

    Page {
        Column(Modifier.fillMaxSize()) {
            ScreenTitle(
                title = feed?.title ?: viewLabel(view),
                // Inside a channel there is somewhere to go back to, and an arrow that says so.
                onBack = if (feed != null) ({ app.prefs.setView(Prefs.VIEW_CHANNELS) }) else null,
                trailing = "⋯",
                onTrailing = { menu = true },
                onTitle = { views = true },
                // On the home screen the title is the choice of list, and looks like the control it is.
                prominent = feed == null,
                // Inside a channel the bar is for that channel: ↻ fetches it alone, and adding
                // another feed belongs to the lists — which leaves the name room to be read.
                actions = if (feed != null) listOf("↻" to { activity.refreshOne(feed.id); Unit })
                else listOf(
                    "↻" to { activity.refreshAll() },
                    "+" to { nav.push(Screen.Add(clipboardUrl(clipboard.getText()?.text))) },
                ),
            )
            PullToRefresh(onRefresh = { if (feed != null) activity.refreshOne(feed.id) else activity.refreshAll() }, modifier = Modifier.weight(1f)) { pulled ->
                LazyColumn(pulled.fillMaxSize(), state = nav.listState(feed?.id ?: view), contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)) {
                    if (Refresher.Live.running > 0) {
                        item {
                            Small(
                                stringResource(
                                    R.string.refreshing_n,
                                    Refresher.Live.total - Refresher.Live.running + 1, Refresher.Live.total,
                                ),
                                Modifier.padding(horizontal = rowPadH, vertical = 8.dp),
                            )
                        }
                    }
                    if (activity.busy.isNotBlank()) {
                        item { Small(activity.busy, Modifier.padding(horizontal = rowPadH, vertical = 8.dp)) }
                    }
                    if (showingChannels) {
                        if (channels.isEmpty()) item { Hint(stringResource(R.string.empty_no_feeds)) }
                        items(channels, key = { it.id }) { f ->
                            val latest = remember(all, f.id) { app.store.episodesOf(f.id).firstOrNull()?.published ?: 0L }
                            val unheard = remember(all, f.id) { app.store.unplayedCount(f.id) }
                            FeedRow(f, app, latest, unheard,
                                onClick = { app.prefs.setView(f.id) },
                                onLongPress = { feedMenu = f.id })
                        }
                    } else {
                        if (episodes.isEmpty()) {
                            item {
                                Hint(
                                    when {
                                        feeds.isEmpty() -> stringResource(R.string.empty_no_feeds)
                                        view == Prefs.VIEW_FAVOURITES -> stringResource(R.string.empty_favourites)
                                        view == Prefs.VIEW_DOWNLOADED -> stringResource(R.string.empty_downloaded)
                                        else -> stringResource(R.string.empty_feed)
                                    }
                                )
                            }
                        }
                        if (feed != null && shelves.isNotEmpty()) {
                            val open = nav.openSeasons[feed.id] ?: setOf(Seasons.open(shelves, episodes))
                            shelves.forEach { shelf ->
                                val isOpen = shelf.season in open
                                item(key = "season:${shelf.season}") {
                                    SeasonRow(shelf, isOpen) {
                                        nav.openSeasons[feed.id] = if (isOpen) open - shelf.season else open + shelf.season
                                    }
                                }
                                if (isOpen) items(shelf.episodes, key = { it.id }) { e ->
                                    EpisodeRow(
                                        e, app, activity,
                                        onClick = { activity.open(e, nav) },
                                        onLongPress = { rowMenu = e.id },
                                    )
                                }
                            }
                        } else items(listed, key = { it.id }) { e ->
                            EpisodeRow(
                                e, app, activity, withFeed = feed == null,
                                onClick = { activity.open(e, nav) },
                                onLongPress = { rowMenu = e.id },
                            )
                        }
                        // A YouTube feed carries its latest fifteen and nothing else; the rest of
                        // the channel is only reachable through its own page, which yt-dlp reads.
                        if (feed != null && feed.kind == Kind.YOUTUBE && Extractor.AVAILABLE) {
                            item {
                                Rule()
                                TextRow(
                                    stringResource(R.string.load_older),
                                    secondary = stringResource(R.string.load_older_hint),
                                    size = LocalTypo.current.title,
                                ) { activity.loadOlder(feed) }
                            }
                        }
                    }
                }
            }
            Rule()
            val current = all.firstOrNull { it.id == activity.ui.mediaId }
            if (current != null) {
                EpisodeRow(
                    current, app, activity, inverted = true, withFeed = feed == null,
                    onClick = { nav.push(Screen.Player(current.id)) },
                    onLongPress = { rowMenu = current.id },
                )
            }
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        }

        // The tick sits on the label, not under it: on its own line it read as a second setting.
        if (views) TextMenu(null, Prefs.VIEWS.map { v ->
            MenuItem(viewLabel(v) + if (v == view) "  ✓" else "") { app.prefs.setView(v) }
        }, onDismiss = { views = false })

        if (menu) TextMenu(null, buildList {
            if (feed != null) add(MenuItem(stringResource(R.string.channel_settings), secondary = feed.title) { nav.push(Screen.Channel(feed.id)) })
            add(MenuItem(stringResource(R.string.search)) { nav.searchQuery = ""; nav.push(Screen.Search) })
            add(MenuItem(stringResource(R.string.refresh)) { activity.refreshAll() })
            add(MenuItem(stringResource(R.string.add_feed)) { nav.push(Screen.Add(clipboardUrl(clipboard.getText()?.text))) })
            add(MenuItem(stringResource(R.string.import_opml)) { activity.importOpml() })
            add(MenuItem(stringResource(R.string.export_opml), secondary = Exports.OPML_NAME) { activity.exportOpml() })
        }, onDismiss = { menu = false }, footer = listOf(
            MenuItem(themeName(Palettes.next(settings.theme))) { app.prefs.nextTheme() },
            MenuItem(stringResource(R.string.settings)) { nav.push(Screen.Settings) },
        ))

        rowMenu?.let { id ->
            val e = all.firstOrNull { it.id == id }
            if (e == null) rowMenu = null else EpisodeMenu(e, app, activity, nav, onDismiss = { rowMenu = null })
        }

        feedMenu?.let { id ->
            val f = feeds.firstOrNull { it.id == id }
            if (f == null) feedMenu = null else FeedMenu(f, app, activity, nav, onDismiss = { feedMenu = null })
        }
    }
}

@Composable
private fun Hint(text: String) = Small(text, Modifier.padding(horizontal = rowPadH, vertical = 16.dp), maxLines = 6)

// ---------------------------------------------------------------------------------------------
// Adding a podcast. One field takes either: an address (the clipboard's is offered, selected, so
// the first key replaces it), which is subscribed to as before; or a few words of a name, which
// are looked up in the public directories as one types. A found podcast is shown first
// (PreviewScreen); the address of its feed then goes down the same road as a pasted one.
// ---------------------------------------------------------------------------------------------

/** An address rather than a name: a scheme, or a host with a dot and no spaces. */
fun looksLikeAddress(text: String): Boolean {
    val s = text.trim()
    return clipboardUrl(s).isNotEmpty() || Regex("^[^\\s/]+\\.[a-zA-Z]{2,}(/\\S*)?$").matches(s)
}

/** A secondary line is read at a glance; past 44 characters it runs into the edge. */
fun cut(text: String, max: Int = 44): String = if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"

@Composable
fun AddScreen(nav: Nav, app: App, activity: MainActivity, initial: String) {
    val feeds by app.store.feeds.collectAsState()
    var field by remember { mutableStateOf(TextFieldValue(initial, selection = TextRange(0, initial.length))) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    BackHandler { nav.pop() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val text = field.text.trim()
    val address = looksLikeAddress(text)
    var outcome by remember { mutableStateOf<Catalogue.Outcome?>(null) }
    var searching by remember { mutableStateOf(false) }
    // As one types, once the typing pauses: each new letter cancels the search before it.
    LaunchedEffect(text, address) {
        outcome = null
        searching = false
        if (address || text.length < 2) return@LaunchedEffect
        delay(600)
        searching = true
        try {
            outcome = Catalogue.search(text, java.util.Locale.getDefault().country)
        } finally {
            searching = false
        }
    }

    Page {
        Column(Modifier.fillMaxSize().imePadding()) {
            ScreenTitle(stringResource(R.string.add_title), onBack = { nav.pop() })
            ReaderTextField(
                value = field,
                onValueChange = { field = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 12.dp).focusRequester(focus),
                placeholder = stringResource(R.string.add_field_hint),
                imeAction = if (address) ImeAction.Go else ImeAction.Search,
                onImeAction = { if (address) activity.subscribe(text) else focusManager.clearFocus() },
                keyboard = androidx.compose.ui.text.input.KeyboardType.Uri,
            )
            Rule()
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)) {
                if (activity.busy.isNotBlank()) {
                    item { Small(activity.busy, Modifier.padding(horizontal = rowPadH, vertical = 8.dp)) }
                }
                when {
                    address -> item {
                        TextRow(stringResource(R.string.subscribe_address), secondary = cut(text)) { activity.subscribe(text) }
                    }
                    text.length < 2 -> item { Hint(stringResource(R.string.add_hint)) }
                    searching || outcome == null -> item { Hint(stringResource(R.string.catalogue_searching)) }
                    else -> {
                        val out = outcome!!
                        if (out.found.isEmpty()) item {
                            Hint(stringResource(if (out.failed.size >= 2) R.string.catalogue_offline else R.string.catalogue_nothing))
                        }
                        items(out.found, key = { Catalogue.key(it.url) }) { f ->
                            val followed = feeds.firstOrNull { Catalogue.key(it.url) == Catalogue.key(f.url) }
                            // A tap shows the podcast first — what it is about, its latest
                            // episodes — and subscribing is a word on that screen. Tapping a
                            // name used to subscribe on the spot, which was more than one meant.
                            FoundRow(f, followed != null) { focusManager.clearFocus(); nav.push(Screen.Preview(f)) }
                        }
                        if (out.found.isNotEmpty() || out.failed.size == 1) item {
                            Small(
                                if (out.failed.size == 1) stringResource(R.string.catalogue_one_failed, out.failed[0])
                                else stringResource(R.string.catalogue_source),
                                Modifier.padding(horizontal = rowPadH, vertical = 12.dp), maxLines = 3,
                            )
                        }
                    }
                }
            }
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        }
    }
}

/** A podcast from a directory: its name on up to two lines — they are long, and alike at the start. */
@Composable
private fun FoundRow(f: Catalogue.Found, followed: Boolean, onClick: () -> Unit) {
    val who = f.author.ifBlank { Refresher.hostOf(f.url) }
    val tiles = LocalColors.current.tiles
    Column(
        Modifier.fillMaxWidth().tileCard().heightIn(min = 44.dp).noRippleClickable(onClick = onClick)
            .padding(horizontal = if (tiles) rowPadH - tileGap else rowPadH, vertical = rowPadV * 0.7f)
    ) {
        T(f.title, maxLines = 2, align = TextAlign.Start)
        Small(cut(if (followed) stringResource(R.string.already_followed) + " · " + who else who), maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------
// Search: over what is already here — the channels one follows and their episodes. Nothing is
// asked of anyone else's directory, which is also why it works with the connection off.
// ---------------------------------------------------------------------------------------------

@Composable
fun SearchScreen(nav: Nav, app: App, activity: MainActivity) {
    val feeds by app.store.feeds.collectAsState()
    val all by app.store.episodes.collectAsState()
    var query by nav::searchQuery
    var rowMenu by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    BackHandler { nav.pop() }
    // The keyboard comes up for a new search, not over results one is coming back to.
    LaunchedEffect(Unit) { if (query.isBlank()) focus.requestFocus() }

    val needle = query.trim().lowercase()
    val channels = remember(needle, feeds) {
        if (needle.length < 2) emptyList() else feeds.filter { it.title.lowercase().contains(needle) }.sortedBy { it.title.lowercase() }
    }
    val episodes = remember(needle, all) {
        if (needle.length < 2) emptyList()
        else all.filter { it.title.lowercase().contains(needle) }.sortedByDescending { it.published }.take(300)
    }

    Page {
        Column(Modifier.fillMaxSize().imePadding()) {
            ScreenTitle(stringResource(R.string.search), onBack = { nav.pop() })
            ReaderTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 12.dp).focusRequester(focus),
                placeholder = stringResource(R.string.search_hint),
                imeAction = ImeAction.Search,
            )
            Rule()
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 4.dp, bottom = 12.dp)) {
                if (needle.length >= 2 && channels.isEmpty() && episodes.isEmpty()) {
                    item { Hint(stringResource(R.string.search_nothing)) }
                }
                items(channels, key = { "f" + it.id }) { f ->
                    val unheard = remember(all, f.id) { app.store.unplayedCount(f.id) }
                    val latest = remember(all, f.id) { app.store.episodesOf(f.id).firstOrNull()?.published ?: 0L }
                    FeedRow(f, app, latest, unheard,
                        onClick = { app.prefs.setView(f.id); nav.home() },
                        onLongPress = { app.prefs.setView(f.id); nav.home() })
                }
                if (channels.isNotEmpty() && episodes.isNotEmpty()) item { Rule(Modifier.padding(vertical = 6.dp)) }
                items(episodes, key = { "e" + it.id }) { e ->
                    EpisodeRow(
                        e, app, activity, withFeed = true,
                        onClick = { activity.open(e, nav) },
                        onLongPress = { rowMenu = e.id },
                    )
                }
            }
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        }
        rowMenu?.let { id ->
            val e = all.firstOrNull { it.id == id }
            if (e == null) rowMenu = null else EpisodeMenu(e, app, activity, nav, onDismiss = { rowMenu = null })
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The player: the time, large; a rule to tap; −5 · play · +10; the speed; then what the episode
// is about, because a podcast's notes are text and this app shows text.
// ---------------------------------------------------------------------------------------------

@Composable
fun PlayerScreen(nav: Nav, app: App, activity: MainActivity, wanted: String?) {
    val context = LocalContext.current
    val typo = LocalTypo.current
    val colors = LocalColors.current
    val tick = rememberTick()
    val all by app.store.episodes.collectAsState()
    val settings by app.prefs.settings.collectAsState()
    val ui = activity.ui
    // What was asked for first; only then what happens to be playing, and only then the last
    // thing played — which is all this screen had to go on before.
    val episode = all.firstOrNull { it.id == wanted }
        ?: all.firstOrNull { it.id == ui.mediaId }
        ?: all.filter { it.lastPlayed > 0 }.maxByOrNull { it.lastPlayed }
    var menu by remember { mutableStateOf(false) }
    var showChapters by remember { mutableStateOf(false) }
    BackHandler { nav.pop() }
    if (episode == null) { LaunchedEffect(Unit) { nav.pop() }; return }
    val current = ui.mediaId == episode.id
    val playing = current && ui.playing
    // The press is answered before the sound is: the player says when it is filling up, a video
    // is fetched first, and for the first moments after a tap, before the player has anything
    // to report, the tap itself is the reason. A button that stays « ▶ » reads as a press lost.
    var tapped by remember(episode.id) { mutableStateOf(false) }
    LaunchedEffect(tapped, playing) { if (tapped) { if (!playing) delay(2500); tapped = false } }
    val waiting = !playing && ((current && ui.waiting) || activity.playWhenFetched == episode.id || tapped)
    val pos = if (current) ui.positionMs else episode.positionMs
    val dur = if (current && ui.durationMs > 0) ui.durationMs else episode.durationMs
    val feed = app.store.feed(episode.feedId)
    val live = DownloadService.Live
    // A video reached by « load older » comes with a title and a length only: its words — and the
    // times in them — are asked for once, when it is opened.
    LaunchedEffect(episode.id) {
        if (episode.description.isBlank() && com.freedomfighter.readerspodcasts.net.Extractor.AVAILABLE &&
            episode.mediaUrl.contains("youtube.com/")
        ) {
            val got = withContext(Dispatchers.IO) {
                runCatching { com.freedomfighter.readerspodcasts.net.Extractor.describe(context, episode.mediaUrl) }
                    .onFailure { android.util.Log.w("Podcasts", "description of ${episode.mediaUrl} not fetched", it) }.getOrNull()
            } ?: return@LaunchedEffect
            app.store.updateEpisode(episode.id) {
                it.copy(
                    description = got.description.take(10_000),
                    published = if (it.published <= 0L && got.published > 0L) got.published else it.published,
                    durationMs = if (it.durationMs <= 0L && got.durationMs > 0L) got.durationMs else it.durationMs,
                )
            }
        }
    }

    Page {
        Column(Modifier.fillMaxSize()) {
            // The bar names the channel; the episode's own title is given room below, in full.
            // It used to sit in the bar, cut after thirty letters, and could be read nowhere.
            ScreenTitle(
                feed?.title.orEmpty(),
                onBack = { nav.pop() },
                trailing = "⋯",
                onTrailing = { menu = true },
                actions = listOf((if (episode.starred) STAR else "☆") to { activity.star(episode, !episode.starred) }),
            )
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                VSpace(14.dp)
                T(episode.title, Modifier.padding(horizontal = rowPadH), align = TextAlign.Start, maxLines = 5)
                Small(
                    listOf(relativeDate(context, episode.published), if (dur > 0) spoken(context, dur) else "")
                        .filter { it.isNotBlank() }.joinToString(" · "),
                    Modifier.padding(horizontal = rowPadH).padding(top = 2.dp), maxLines = 1,
                )
                VSpace(10.dp)
                // Level with the clock, the two things one reaches for while listening: the speed,
                // which turns on a tap, and the text when there is one to read along.
                Row(Modifier.fillMaxWidth().padding(horizontal = rowPadH), verticalAlignment = Alignment.CenterVertically) {
                    T(clock(pos), Modifier.weight(1f), size = typo.big, align = TextAlign.Start, maxLines = 1)
                    // With a colour theme the two words are small cards, chips beside the clock.
                    val chip = if (colors.tiles) Modifier.clip(RoundedCornerShape(tileCorner)).background(colors.tile) else Modifier
                    T(
                        speedLabel(settings.speed),
                        Modifier.padding(start = if (colors.tiles) 8.dp else 0.dp).then(chip).noRippleClickable(onClick = {
                            tick()
                            val i = Prefs.SPEEDS.indexOf(settings.speed).let { if (it < 0) 1 else it }
                            activity.setSpeed(Prefs.SPEEDS[(i + 1) % Prefs.SPEEDS.size])
                        }).padding(horizontal = if (colors.tiles) 14.dp else 0.dp).padding(start = if (colors.tiles) 0.dp else 16.dp, top = 12.dp, bottom = 12.dp),
                        size = typo.title, align = TextAlign.End, maxLines = 1,
                    )
                    if (episode.transcript) {
                        T(
                            stringResource(R.string.read_text),
                            Modifier.padding(start = if (colors.tiles) 8.dp else 0.dp).then(chip).noRippleClickable(onClick = { nav.push(Screen.Text(episode.id)) })
                                .padding(horizontal = if (colors.tiles) 14.dp else 0.dp).padding(start = if (colors.tiles) 0.dp else 24.dp, top = 12.dp, bottom = 12.dp),
                            size = typo.title, align = TextAlign.End, maxLines = 1,
                        )
                    }
                }
                var width by remember { mutableIntStateOf(1) }
                Box(
                    Modifier.fillMaxWidth().padding(horizontal = rowPadH).height(44.dp)
                        .onSizeChanged { width = it.width }
                        .pointerInput(dur, current, episode.id) {
                            detectTapGestures { o: Offset ->
                                if (dur > 0) {
                                    val p = (o.x / width * dur).toLong().coerceIn(0, dur)
                                    if (current) activity.seekTo(p) else activity.play(episode.copy(positionMs = p))
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) { Progress(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f) }
                Row(Modifier.fillMaxWidth()) {
                    Box(Modifier.weight(1f)) {
                        Side(end = false) { Control(stringResource(R.string.back5), Modifier.fillMaxWidth()) { tick(); if (current) activity.seekBy(-5_000) } }
                    }
                    Box(Modifier.weight(1f)) {
                        Side(start = false, end = false) {
                            Control(
                                when { playing -> "❚❚"; waiting -> waitingLabel(); else -> "▶" },
                                Modifier.fillMaxWidth(), inverted = playing || waiting
                            ) { tick(); if (!playing) tapped = true; if (current) activity.toggle() else activity.play(episode) }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        Side(start = false, end = false) { Control(stringResource(R.string.fwd10), Modifier.fillMaxWidth()) { tick(); if (current) activity.seekBy(10_000) } }
                    }
                    // A longer jump, for what is not worth hearing and goes on for a while.
                    Box(Modifier.weight(1f)) {
                        Side(start = false) { Control(stringResource(R.string.fwd30), Modifier.fillMaxWidth()) { tick(); if (current) activity.seekBy(30_000) } }
                    }
                }
                // Said each time a stretch is jumped over, with the way back to it.
                val skipped = ui.skipped?.takeIf { current && it.episodeId == episode.id }
                if (skipped != null) {
                    TextRow(
                        stringResource(skippedLabel(skipped.segment.category)) + " · " + stringResource(R.string.go_back),
                        inverted = true, size = typo.title,
                    ) { tick(); activity.unskip(skipped) }
                }
                // Chapters, when the description holds a list of them: the row says where one is
                // and opens the whole table, and a chapter chosen sends the sound to its start.
                val chapters = remember(episode.description, dur) { Chapters.parse(episode.description, dur) }
                if (chapters.isNotEmpty()) {
                    val here = Chapters.at(chapters, pos)
                    TextRow(
                        here?.title ?: stringResource(R.string.chapters),
                        secondary = stringResource(R.string.chapters_of, chapters.size),
                        size = typo.title,
                    ) { showChapters = true }
                    Chapters.next(chapters, pos)?.let { next ->
                        TextRow(
                            stringResource(R.string.next_chapter),
                            secondary = clock(next.startMs) + " · " + next.title,
                            size = typo.title,
                        ) { tick(); activity.seekOrPlay(episode, next.startMs) }
                    }
                }
                // What the episode is about comes before what can be done with it: one opens an
                // episode to find out whether to listen, and the notes used to start under the
                // fold, below five rows of actions. Long notes are folded, not the other way round.
                if (episode.description.isNotBlank()) {
                    Rule(Modifier.padding(vertical = 8.dp))
                    var unfolded by remember(episode.id) { mutableStateOf(false) }
                    var overflows by remember(episode.id) { mutableStateOf(false) }
                    LinkedText(
                        episode.description, Modifier.padding(horizontal = rowPadH, vertical = 6.dp),
                        size = typo.title,
                        maxLines = if (unfolded) Int.MAX_VALUE else 8,
                        onOverflow = { if (!unfolded) overflows = it },
                        onCopied = { activity.toast(context.getString(R.string.copied)) },
                        durationMs = dur,
                        onTime = { ms -> tick(); activity.seekOrPlay(episode, ms) },
                    )
                    if (overflows && !unfolded) {
                        Small(
                            stringResource(R.string.read_on),
                            Modifier.fillMaxWidth().tileCard().noRippleClickable(onClick = { unfolded = true })
                                .padding(horizontal = if (colors.tiles) rowPadH - tileGap else rowPadH, vertical = 10.dp),
                            maxLines = 1,
                        )
                    }
                }
                Rule(Modifier.padding(vertical = 8.dp))
                when {
                    live.id == episode.id -> TextRow(
                        live.phase.ifBlank { stringResource(R.string.downloading, live.percent) },
                        secondary = stringResource(R.string.stop_download), size = typo.title,
                    ) { activity.cancelDownload(episode) }
                    episode.id in live.waiting -> TextRow(stringResource(R.string.download_waiting), secondary = stringResource(R.string.stop_download), size = typo.title) { activity.cancelDownload(episode) }
                    episode.downloaded -> TextRow(stringResource(R.string.remove_from_phone), secondary = stringResource(R.string.on_the_phone), size = typo.title) { activity.deleteFile(episode) }
                    else -> TextRow(stringResource(R.string.download), secondary = stringResource(R.string.streaming_hint), size = typo.title) { activity.download(episode) }
                }
                TextRows(episode, app, activity, nav)
                // The whole of it, wrapped: an error from yt-dlp says what is wrong in a sentence,
                // and a row that cut it to one line said nothing anyone could act on.
                if (live.errorId == episode.id && live.error.isNotBlank() && live.id != episode.id) {
                    Small(live.error, Modifier.padding(horizontal = rowPadH, vertical = 8.dp), maxLines = 8)
                }
                VSpace(16.dp)
            }
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        }
        if (menu) EpisodeMenu(episode, app, activity, nav, onDismiss = { menu = false }, inPlayer = true)
        if (showChapters) {
            val chapters = Chapters.parse(episode.description, dur)
            val here = Chapters.at(chapters, pos)
            TextMenu(stringResource(R.string.chapters), chapters.map { c ->
                MenuItem(c.title, secondary = clock(c.startMs) + (if (c == here) "  ✓" else "")) {
                    activity.seekOrPlay(episode, c.startMs)
                }
            }, onDismiss = { showChapters = false })
        }
        activity.transcribing?.let { id ->
            val asked = all.firstOrNull { it.id == id }
            if (asked == null) activity.closeTranscribeSheet()
            else TranscribeSheet(asked, activity, onDismiss = { activity.closeTranscribeSheet() })
        }
    }
}

/**
 * What can be done with the words of an episode: write them down, read them along with the
 * sound, put them into the language one reads in. All of it happens on the telephone, which is
 * why each row says how far it has got rather than pretending to be instant.
 */
@Composable
fun TextRows(episode: Episode, app: App, activity: MainActivity, nav: Nav) {
    val context = LocalContext.current
    val typo = LocalTypo.current
    val live = TranscribeService.Live
    val mine = live.id == episode.id
    val doubt = live.doubts[episode.id]
    val reading = Prefs.deviceLanguage()
    // A text already written stays readable whatever else is going on: hiding it while its
    // translation was being worked out took away the very thing one had waited for.
    when {
        mine -> TextRow(
            TranscribeService.phaseLabel(context, live.phase, live.percent),
            secondary = stringResource(R.string.stop_transcription), size = typo.title,
        ) { activity.cancelTranscription() }

        episode.id in live.waiting -> TextRow(
            stringResource(R.string.phase_waiting),
            secondary = stringResource(R.string.stop_transcription), size = typo.title,
        ) { activity.cancelTranscription() }

        doubt != null && !episode.transcript -> LanguageQuestion(episode, doubt, activity)

        episode.transcript -> {
            if (doubt != null) LanguageQuestion(episode, doubt, activity)
            // The text as a text, for reading rather than listening: the paragraphs the .txt has,
            // in the app, with nothing moving under them. The language it was written down in is
            // said under it, so a talk taken for another language shows before it is read.
            TextRow(
                stringResource(R.string.read_transcript),
                secondary = if (episode.transcriptLanguage.isNotBlank()) stringResource(R.string.language_heard, spokenName(episode.transcriptLanguage))
                            else stringResource(R.string.read_transcript_hint),
                size = typo.title,
            ) { nav.push(Screen.Read(episode.id)) }
            TranslateRow(episode, activity, reading)
        }

        !episode.downloaded -> TextRow(
            stringResource(R.string.transcribe),
            secondary = stringResource(R.string.transcribe_needs_file), size = typo.title,
        ) { activity.download(episode) }

        else -> TextRow(
            stringResource(R.string.transcribe),
            secondary = stringResource(R.string.transcribe_hint), size = typo.title,
        ) { activity.askTranscribe(episode) }
    }
    if (live.errorId == episode.id && live.error.isNotBlank() && !mine) {
        Small(live.error, Modifier.padding(horizontal = rowPadH, vertical = 8.dp), maxLines = 8)
    }
}

/**
 * Translating is only offered when it would change anything — a talk already in the language one
 * reads needs none — and the phone that cannot hold the model is told so rather than left to
 * discover it when the process dies.
 */
@Composable
private fun TranslateRow(episode: Episode, activity: MainActivity, reading: String) {
    val context = LocalContext.current
    val typo = LocalTypo.current
    if (episode.transcriptLanguage.isNotBlank() && episode.transcriptLanguage == reading) return
    if (episode.translation == reading) return
    val roomy = remember { TranslateModel.phoneCanHoldIt(context) }
    val here = remember { TranslateModel.isDownloaded(context) }
    val secondary = when {
        !roomy -> stringResource(R.string.translate_needs_memory, TranslateModel.phoneMemoryGb(context))
        here -> stringResource(R.string.translate_hint)
        else -> "${TranslateModel.MB} MB · " + stringResource(R.string.model_not_yet)
    }
    TextRow(
        stringResource(R.string.translate_into, languageName(reading)),
        secondary = secondary, size = typo.title,
        onClick = if (!roomy) null else ({ activity.translate(episode, reading) }),
    )
}

/** What is advised here: whole talks, so the model that keeps the wait to something bearable. */
private val RECOMMENDED = Models.NORMAL

/**
 * Asked before every transcription: the language spoken and the quality. High is Whisper
 * large-v3-turbo — better punctuation, much slower on a telephone.
 */
@Composable
fun TranscribeSheet(episode: Episode, activity: MainActivity, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalColors.current
    val typo = LocalTypo.current
    // The language is found by listening unless one is chosen. A language given by default — the
    // phone's, then the channel's last one — was twice taken for granted over a talk in another
    // one, and whisper told the wrong language writes a fluent translation nobody notices until
    // reading. What this channel was last written down in stays in the list, second, marked as
    // last time: a shortcut one taps, not a choice made on one's behalf.
    val suggested = remember(episode.feedId) {
        feedLanguage(activity.app.store.episodes.value, episode.feedId)
    }
    var language by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf(Models.DEFAULT) }
    var picking by remember { mutableStateOf(false) }
    val downloading by Models.downloading.collectAsState()
    BackHandler(onBack = onDismiss)
    val tiles = colors.tiles
    Box(Modifier.fillMaxSize().background(colors.bg.copy(alpha = 0.6f)).noRippleClickable(onClick = onDismiss)) {
        CompositionLocalProvider(LocalInTile provides true) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                // a rounded card with a colour theme, as the kit's menus
                .then(if (tiles) Modifier.padding(horizontal = tileGap).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)) else Modifier)
                .background(if (tiles) colors.tile else colors.bg).noRippleClickable { }
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            if (tiles) Spacer(Modifier.height(10.dp)) else Rule(color = colors.fg)
            Small(episode.title, Modifier.padding(horizontal = rowPadH).padding(top = 14.dp, bottom = 2.dp), maxLines = 1)
            TextRow(
                spokenLanguage(language),
                secondary = stringResource(R.string.language), size = typo.title,
            ) { picking = true }
            Rule(Modifier.padding(vertical = 4.dp))
            Models.ALL.forEach { m ->
                val state = when {
                    Models.isDownloaded(context, m) -> ""
                    downloading >= 0 -> " · " + stringResource(R.string.phase_model, downloading)
                    else -> " · " + stringResource(R.string.model_not_yet)
                }
                // A causerie is an hour long: the careful model is four times slower, which on a
                // telephone is the difference between half an hour and an afternoon. Measured.
                val note = when {
                    m == RECOMMENDED -> " · " + stringResource(R.string.recommended)
                    m == Models.HIGH -> " · " + stringResource(R.string.quality_high_hint)
                    else -> ""
                }
                TextRow(
                    stringResource(if (m == Models.HIGH) R.string.quality_high else R.string.quality_normal),
                    inverted = quality == m.key, secondary = stringResource(R.string.size_mb, m.mb) + note + state, size = typo.title,
                ) { quality = m.key }
            }
            if (tiles) Canvas(Modifier.fillMaxWidth().padding(horizontal = rowPadH, vertical = 6.dp).height(1.dp)) { drawRect(colors.press) }
            else Rule(color = colors.fg)
            // The language is said on the button itself, the whole width: it cannot be missed on
            // the way to pressing it. "Start", not "write it down": the sheet says what it is about.
            TextRow(
                stringResource(R.string.action_start),
                inverted = true,
                secondary = stringResource(R.string.language_named, spokenName(language)),
                size = typo.title,
            ) { activity.transcribe(episode, language, quality); onDismiss() }
            TextRow(stringResource(R.string.action_cancel), size = typo.title, onClick = onDismiss)
            if (tiles) Spacer(Modifier.height(8.dp))
        }
        }
    }
    if (picking) TextMenu(
        stringResource(R.string.language),
        // Listening first, then the channel's last language, then the usual ones.
        languageChoices(suggested, Prefs.deviceLanguage()).map { code ->
            val ticked = code == language
            val last = if (code == suggested) stringResource(R.string.language_last_time) else null
            MenuItem(
                spokenLanguage(code),
                secondary = when {
                    ticked && last != null -> "✓ · $last"
                    ticked -> "✓"
                    else -> last
                },
            ) { language = code }
        },
        onDismiss = { picking = false },
    )
}

/**
 * The episode plainly speaks another language than the one chosen by hand: said where its text
 * would be, before minutes are spent writing it down in the wrong one. The language heard comes
 * first and stands out; either answer is kept for this episode and not asked again.
 */
@Composable
private fun LanguageQuestion(episode: Episode, doubt: TranscribeService.Doubt, activity: MainActivity) {
    val typo = LocalTypo.current
    Small(
        stringResource(R.string.language_doubt, spokenName(doubt.heard), spokenName(doubt.chosen)),
        Modifier.padding(horizontal = rowPadH, vertical = 8.dp), color = LocalColors.current.fg, maxLines = 4,
    )
    for (code in listOf(doubt.heard, doubt.chosen)) {
        TextRow(
            stringResource(R.string.transcribe_lang, spokenName(code)),
            inverted = code == doubt.heard, size = typo.title,
        ) {
            TranscribeService.Live.doubts.remove(episode.id)
            activity.transcribe(episode, code, doubt.model, sure = true)
        }
    }
}

/** The language whisper is told to expect, in the pick list; "" means it is found by listening. */
@Composable
fun spokenLanguage(code: String): String =
    if (code.isBlank()) stringResource(R.string.language_auto) else languageName(code)

/** A language in the phone's own words, inside a sentence: "anglais" on a French phone. */
@Composable
fun spokenName(code: String): String {
    if (code.isBlank()) return stringResource(R.string.language_auto)
    val here = LocalContext.current.resources.configuration.locales[0]
    return java.util.Locale(code).getDisplayLanguage(here).ifBlank { code }
}

/** A language as it is said in itself: "français", "English". */
fun languageName(code: String): String =
    java.util.Locale(code).getDisplayLanguage(java.util.Locale(code)).replaceFirstChar { it.lowercase() }


/** The line said when a stretch of this kind has just been jumped over. */
fun skippedLabel(category: String): Int = when (category) {
    "selfpromo" -> R.string.skipped_selfpromo
    "interaction" -> R.string.skipped_interaction
    else -> R.string.skipped_sponsor
}

/**
 * The play button while the sound is on its way — a stream filling up, a video being fetched
 * first. The glyph stays and dots come and go after it: the press was taken, the sound follows.
 */
@Composable
fun waitingLabel(): String {
    val step by produceState(0) { while (true) { delay(400); value = (value + 1) % 3 } }
    return "▶ " + "· ".repeat(step + 1).trim()
}

@Composable
private fun Control(label: String, modifier: Modifier, inverted: Boolean = false, onClick: () -> Unit) {
    val colors = LocalColors.current
    val typo = LocalTypo.current
    // With a colour theme each control is a card; the play button keeps the accent while it sounds.
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val bg = when {
        inverted -> colors.accent
        colors.tiles && pressed -> colors.press
        colors.tiles -> colors.tile
        else -> Color.Transparent
    }
    Box(
        modifier.height(if (colors.tiles) 84.dp else 76.dp).tileCard(bg).background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        T(label, size = typo.title, color = if (inverted) colors.onAccent else colors.fg, align = TextAlign.Center, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------
// Settings: what the app opens on, what it does by itself, the two files it exchanges, the look.
// ---------------------------------------------------------------------------------------------

@Composable
fun SettingsScreen(nav: Nav, app: App, activity: MainActivity) {
    val s by app.prefs.settings.collectAsState()
    val context = LocalContext.current
    val colors = LocalColors.current
    val typo = LocalTypo.current
    var prompt by remember { mutableStateOf<String?>(null) }
    var importingModel by remember { mutableStateOf(false) }
    var importModelMsg by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val pickModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        importingModel = true
        importModelMsg = ""
        scope.launch {
            val slot = withContext(Dispatchers.IO) {
                val allowed = setOf(Models.NORMAL.file, Models.HIGH.file, TranslateModel.FILE)
                val allSlots = listOf(Models.NORMAL.file, Models.HIGH.file, "qwen2.5-3b-instruct-q4_k_m.gguf", TranslateModel.FILE)
                val preExisting = allSlots.filter { ModelFiles.own(context, it).isFile }.toSet()
                val hint = runCatching {
                    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
                val got = ModelFiles.importLocalUri(context, uri, hint)
                if (got != null && got !in allowed) {
                    if (got !in preExisting) {
                        ModelFiles.own(context, got).delete()
                        ModelFiles.refresh()
                    }
                    null
                } else got
            }
            importingModel = false
            val msg = if (slot != null) context.getString(R.string.local_model_imported, slot)
            else context.getString(R.string.local_model_unrecognised)
            importModelMsg = msg
            activity.toast(msg)
        }
    }
    val all by app.store.episodes.collectAsState()
    BackHandler { nav.pop() }
    Page {
        Column(Modifier.fillMaxSize()) {
            ScreenTitle(stringResource(R.string.settings), onBack = { nav.pop() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
                // One line per setting, as in Reader's Tasks: rows all reading "on" above their
                // label are a column one deciphers rather than reads.
                Setting(R.string.opens_on, viewLabel(s.defaultView)) {
                    val i = Prefs.VIEWS.indexOf(s.defaultView).let { if (it < 0) 0 else it }
                    app.prefs.setDefaultView(Prefs.VIEWS[(i + 1) % Prefs.VIEWS.size])
                }
                Setting(R.string.wifi_only, onOff(s.wifiOnly)) { app.prefs.setWifiOnly(!s.wifiOnly) }
                Setting(R.string.auto_refresh, onOff(s.autoRefresh)) { app.prefs.setAutoRefresh(!s.autoRefresh) }
                Setting(
                    R.string.delete_when_played, onOff(s.deleteWhenPlayed),
                    secondary = R.string.delete_when_played_hint,
                ) { app.prefs.setDeleteWhenPlayed(!s.deleteWhenPlayed) }
                Setting(R.string.hide_short, onOff(s.hideShort), secondary = R.string.hide_short_hint) { app.prefs.setHideShort(!s.hideShort) }
                // Only where YouTube plays at all; the hint says what leaves the phone, and it is
                // not one line long, so it is a paragraph of its own.
                if (com.freedomfighter.readerspodcasts.net.Extractor.AVAILABLE) {
                    Setting(R.string.skip_sponsors, onOff(s.skipSponsors)) { app.prefs.setSkipSponsors(!s.skipSponsors) }
                    Small(stringResource(R.string.skip_sponsors_hint), Modifier.padding(horizontal = rowPadH).padding(bottom = 6.dp), maxLines = 6)
                }
                Rule(Modifier.padding(vertical = 8.dp))
                Small(stringResource(R.string.exchange_hint), Modifier.padding(horizontal = rowPadH).padding(bottom = 6.dp), maxLines = 6)
                TextRow(stringResource(R.string.export_opml), secondary = Exports.OPML_NAME, size = typo.title) { activity.exportOpml() }
                TextRow(stringResource(R.string.import_opml), size = typo.title) { activity.importOpml() }
                TextRow(stringResource(R.string.export_settings), secondary = Exports.SETTINGS_NAME, size = typo.title) { activity.exportSettings() }
                TextRow(stringResource(R.string.import_settings), size = typo.title) { activity.importSettings() }
                Rule(Modifier.padding(vertical = 8.dp))
                // The transcripts, sent to the library of Reader's Books.
                Small(stringResource(R.string.shelf_hint), Modifier.padding(horizontal = rowPadH).padding(bottom = 6.dp), maxLines = 12)
                TextRow(s.shelfUrl.ifBlank { stringResource(R.string.shelf_url) }, secondary = stringResource(R.string.shelf_url), size = typo.title) { prompt = "url" }
                TextRow(s.shelfUsername.ifBlank { stringResource(R.string.shelf_username) }, secondary = stringResource(R.string.shelf_username), size = typo.title) { prompt = "username" }
                TextRow(if (s.shelfPassword.isEmpty()) stringResource(R.string.shelf_password) else "••••••••", secondary = stringResource(R.string.shelf_password), size = typo.title) { prompt = "password" }
                TextRow(stringResource(R.string.shelf_import), size = typo.title) { activity.importShelf() }
                if (com.freedomfighter.readerspodcasts.net.Shelf.configured(s)) {
                    val waiting = remember(all) { com.freedomfighter.readerspodcasts.net.Shelf.pending(app).size }
                    val made = remember(all) { all.count { it.transcript } }
                    TextRow(
                        if (waiting > 0) pluralStringResource(R.plurals.shelf_waiting, waiting, waiting) else pluralStringResource(R.plurals.shelf_sent, made, made),
                        secondary = when {
                            s.shelfError == "login" -> stringResource(R.string.shelf_refused)
                            s.shelfError.isNotBlank() -> stringResource(R.string.shelf_failed, s.shelfError)
                            waiting > 0 -> stringResource(R.string.shelf_send)
                            else -> null
                        },
                        size = typo.title,
                    ) { com.freedomfighter.readerspodcasts.net.Shelf.send(app) }
                }
                Rule(Modifier.padding(vertical = 8.dp))
                TextRow(
                    stringResource(R.string.import_local_model),
                    secondary = when {
                        importingModel -> stringResource(R.string.importing_local_model)
                        importModelMsg.isNotBlank() -> importModelMsg
                        else -> stringResource(R.string.import_local_model_hint)
                    },
                    size = typo.title,
                    onClick = if (importingModel) null else ({ pickModel.launch(arrayOf("*/*")) }),
                )
                Rule(Modifier.padding(vertical = 8.dp))
                Setting(R.string.colours, themeName(s.theme)) { app.prefs.nextTheme() }
                Setting(R.string.text_size, when (s.textSize) { TextSize.SMALL -> "S"; TextSize.MEDIUM -> "M"; TextSize.LARGE -> "L" }) {
                    app.prefs.setTextSize(when (s.textSize) { TextSize.SMALL -> TextSize.MEDIUM; TextSize.MEDIUM -> TextSize.LARGE; TextSize.LARGE -> TextSize.SMALL })
                }
                Setting(R.string.font, when (s.font) { FontChoice.SANS -> "sans-serif"; FontChoice.SERIF -> "serif"; FontChoice.MONO -> "mono" }) {
                    app.prefs.setFont(when (s.font) { FontChoice.SANS -> FontChoice.SERIF; FontChoice.SERIF -> FontChoice.MONO; FontChoice.MONO -> FontChoice.SANS })
                }
                Setting(R.string.haptics, onOff(s.haptics)) { app.prefs.setHaptics(!s.haptics) }
                if (com.freedomfighter.readerspodcasts.net.Extractor.AVAILABLE) {
                    Rule(Modifier.padding(vertical = 8.dp))
                    // The app keeps yt-dlp current by itself, once a day before a download; this row
                    // is for the morning when YouTube changes and one does not want to wait.
                    // It shows the version in place, so "already up to date" can be checked.
                    val context = LocalContext.current
                    val version = remember(activity.busy) { com.freedomfighter.readerspodcasts.net.Extractor.version(context) }
                    TextRow(
                        stringResource(R.string.update_ytdlp),
                        secondary = activity.busy.ifBlank { version.ifBlank { stringResource(R.string.update_ytdlp_hint) } },
                        size = typo.title,
                    ) { activity.updateYtdlp() }
                }
                Rule(Modifier.padding(vertical = 8.dp))
                TextRow(
                    stringResource(R.string.app_name) + "  " + com.freedomfighter.readerspodcasts.BuildConfig.VERSION_NAME,
                    secondary = stringResource(R.string.about), size = typo.title,
                ) { }
            }
            Box(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
        }
        prompt?.let { field ->
            TextPrompt(
                stringResource(when (field) { "url" -> R.string.shelf_url; "username" -> R.string.shelf_username; else -> R.string.shelf_password }),
                when (field) { "url" -> s.shelfUrl; "username" -> s.shelfUsername; else -> "" },
                password = field == "password",
                keyboard = if (field == "url") androidx.compose.ui.text.input.KeyboardType.Uri else androidx.compose.ui.text.input.KeyboardType.Text,
                onDone = { v ->
                    when (field) {
                        "url" -> app.prefs.setShelf(v, s.shelfUsername, s.shelfPassword)
                        "username" -> app.prefs.setShelf(s.shelfUrl, v, s.shelfPassword)
                        else -> app.prefs.setShelf(s.shelfUrl, s.shelfUsername, v)
                    }
                    prompt = null
                    com.freedomfighter.readerspodcasts.net.Shelf.send(app)
                },
                onCancel = { prompt = null },
            )
        }
    }
}

@Composable
private fun onOff(v: Boolean) = stringResource(if (v) R.string.on else R.string.off)

/** `label : value` on one line — the punctuation is the language's, hence a format string. */
@Composable
private fun Setting(label: Int, value: String, secondary: Int? = null, onClick: () -> Unit) =
    TextRow(
        stringResource(R.string.setting_line, stringResource(label), value),
        secondary = secondary?.let { stringResource(it) },
        size = LocalTypo.current.title,
        onClick = onClick,
    )
