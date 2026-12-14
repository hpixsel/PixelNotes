package pixel

import androidx.compose.ui.geometry.Offset
import java.net.ServerSocket
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.*

class PixelTests {
    @Test fun zoomPreviewClipsBothPagesWithoutIncludingTheGap() {
        val viewport=Offset(1000f,1000f)
        val first=zoomWindow(Offset(0f,-2600f),viewport,2f)
        val second=zoomWindow(Offset(0f,276f),viewport,2f)
        assertEquals(ZoomWindow(2f,0,2600,1000,228),first)
        assertEquals(ZoomWindow(2f,0,0,1000,724),second)
        assertNull(zoomWindow(Offset(0f,-3000f),viewport,2f))
        assertNull(zoomWindow(Offset.Zero,Offset.Zero,2f))
    }

    @Test fun zoomPreviewAtSixTimesZoomStaysWithinScreenBudget() {
        assertEquals(ZoomWindow(9f,4000,6000,1600,2120),
            zoomWindow(Offset(-4000f,-6000f),Offset(1600f,2120f),9f))
        val large=assertNotNull(zoomWindow(Offset(-50.5f,-20.3f),Offset(5120f,2880f),9f))
        assertEquals(ZoomWindow(4.5f,25,10,2561,1441),large)
    }

    @Test fun colorsAreRememberedPerTool() {
        val store=Store(Files.createTempDirectory("colors").toFile())
        with(Editor(Computer(),Book("A"),store=store) {}) {
            ink=0xffaabbccL
            choose(Tool.Rect); ink=0xff112233L
            choose(Tool.Erase); assertEquals(0xff112233L,ink)
            choose(Tool.Pen); assertEquals(0xffaabbccL,ink)
        }
        with(Editor(Computer(),Book("B"),store=store) {}) {
            assertEquals(0xffaabbccL,ink)
            choose(Tool.Rect); assertEquals(0xff112233L,ink)
            choose(Tool.Line); assertEquals(0xff112233L,ink)
        }
    }
    @Test fun areaEraserSplitsStrokes() {
        // A simplified import stroke: one long segment the eraser crosses in the middle.
        val line=Item(Tool.Pen,listOf(Pt(0f,100f),Pt(400f,100f)),width=2f)
        val parts=line.cut(Pt(200f,100f),20f)!!
        assertEquals(2,parts.size)
        assertTrue(parts[0].right<=181f && parts[1].left>=179f)
        assertEquals(setOf(0f,400f),setOf(parts[0].left,parts[1].right))
        assertNull(line.cut(Pt(200f,200f),20f))
        assertEquals(emptyList(),Item(Tool.Pen,listOf(Pt(5f,5f),Pt(6f,5f))).cut(Pt(5f,5f),10f))
        assertNull(Item(Tool.Rect,listOf(Pt(0f,0f),Pt(50f,50f))).cut(Pt(0f,0f),10f))
    }
    @Test fun roundedRectangleCreationSelectionAndStorage() {
        with(Editor(Computer(),Book("Corners")) {}) {
            resize(WIDTH,HEIGHT)
            choose(Tool.Rect)
            rectCorners=50
            fill=true
            down(Offset(300f,200f)); move(Offset(100f,100f)); up()
            val rect=page.items.single()
            assertEquals(50f,rect.cornerRadius)
            assertTrue(rect.fill)
            assertFalse(rect.hit(Pt(100f,100f),1f))
            assertTrue(rect.hit(Pt(151f,100f),1f))
            assertEquals(50f,rect.moved(Pt(20f,50f)).cornerRadius)
            val lib=Library(listOf(book))
            assertEquals(lib,decode(lib.bytes()))
            selected=setOf(rect.key)
            styleSelected { it.withCorners(10) }
            assertEquals(10f,page.items.single().cornerRadius)
            history(true)
            assertEquals(rect,page.items.single())
            assertEquals("",rect.withCorners(0).text)
            assertEquals(0,rect.withCorners(0).cornerPercent)
            val text=Item(Tool.Text,listOf(Pt(0f,0f)),text="Example")
            assertEquals(text,text.withCorners(25))
        }
    }

    @Test fun smoothingKeepsCornersTipsAndPressure() {
        val first=Pt(0f,0f)
        val mid=Pt(4f,1f,.4f)
        val last=Pt(8f,0f)
        val points=listOf(first,mid)
        assertEquals(points+last,Smoothing.Off.append(points,first,last))
        val result=Smoothing.Gentle.append(points,first,last)
        assertEquals(first,result.first())
        assertEquals(last,result.last())
        assertEquals(mid.force,result[1].force)
        assertTrue(result[1].y<mid.y)
        assertEquals(points+first,Smoothing.Strong.append(points,first,first))
    }

    @Test fun drawingModesRemainOrdinaryEditableObjects() {
        with(Editor(Computer(),Book("Shapes")) {}) {
            resize(WIDTH,HEIGHT)
            choose(Tool.Polygon)
            for(kind in PolygonKind.entries.drop(1)) {
                polygon=kind
                down(Offset(300f,300f)); move(Offset(100f,150f)); up()
                assertEquals(kind.sides,page.items.last().pts.size)
                assertNull(draft)
            }
            choose(Tool.Rect); equalSides=true
            down(Offset(300f,300f)); move(Offset(100f,150f)); up()
            assertEquals(Pt(150f,150f),page.items.last().pts.last())
            choose(Tool.Arrow); angleLock=true
            down(Offset(100f,100f)); move(Offset(260f,112f)); up()
            assertEquals(Pt(260f,100f),page.items.last().pts.last())
            val lib=Library(listOf(book))
            assertEquals(lib,decode(lib.bytes()))
        }
    }

    @Test fun markerEraserProtectsHandwriting() {
        with(Editor(Computer(),Book("Notes")) {}) {
            resize(WIDTH,HEIGHT)
            weight=1.5f
            choose(Tool.Marker); straightMarker=true; markerWidth=38f
            down(Offset(50f,50f)); move(Offset(75f,90f)); move(Offset(100f,50f)); up()
            assertEquals(2,page.items.single().pts.size)
            assertEquals(38f,page.items.single().width)
            choose(Tool.Pen); down(Offset(75f,50f)); up()
            eraseFilter=EraseFilter.Marker
            down(Offset(75f,50f),erase=true); up()
            assertEquals(Tool.Pen,page.items.single().tool)
            assertEquals(1.5f,page.items.single().width)
            history(true)
            selected=setOf(page.items.first().key)
            reorder(true)
            assertEquals(Tool.Marker,page.items.last().tool)
            history(true)
            assertEquals(Tool.Pen,page.items.last().tool)
        }
    }

    @Test fun favoritePensAndCustomColors() {
        assertNull(parseInk("zz0011"))
        assertEquals(0xffab1234L,parseInk("#Ab1234"))
        val folder=Files.createTempDirectory("pens").toFile()
        try {
            val favorite=Favorite(Nib.Mono,BLUE,1.5f,.5f)
            Store(folder).writeFavorites(listOf(favorite))
            val e=Editor(Computer(),Book("Pens")) {}
            Store(folder).favorites().single().applyTo(e)
            assertEquals(favorite,e.favorite())
            assertEquals(0x80L,e.penColor shr 24)
        } finally { folder.deleteRecursively() }
    }

    @Test fun densePagesWithImagesUseScrollPreview() {
        val strokes=List(100) { Item(Tool.Pen,listOf(Pt(1f,1f),Pt(4f,5f))) }
        val image=imageItem(byteArrayOf(1),2f)
        val page=Page(listOf(image)+strokes+image.copy(key=id()))
        assertTrue(page.canPreviewInk())
        assertTrue(page.copy(items=page.items+image.copy(tool=Tool.Table)).canPreviewInk())
        assertTrue(page.copy(pdf="a".repeat(64)).canPreviewInk())
        for(tool in listOf(Tool.Text,Tool.Axes))
            assertTrue(page.copy(items=strokes+image.copy(tool=tool)).canPreviewInk())
    }
    @Test fun previewCostIncludesLongStrokesAndPhotoWorkingSet() {
        val pen=Item(Tool.Pen,List(300) { Pt(it.toFloat(),5f) })
        assertFalse(Page(listOf(pen)).canPreviewInk())
        assertTrue(Page(listOf(pen.copy(nib=Nib.Pencil))).canPreviewInk())
        assertTrue(Page(List(7) { pen.copy(key=id()) }).canPreviewInk())
        val photos=List(4) { imageItem(byteArrayOf(it.toByte()),2f) }
        assertFalse(Page(photos.take(3)).canPreviewInk())
        assertTrue(Page(photos).canPreviewInk())
    }

    @Test fun sampleRoundTrip() {
        assertEquals(samples(),decode(samples().bytes()))
        assertEquals(3,merge(samples(),samples()).books.size)
    }
    @Test fun rejectsBrokenInput() {
        assertFails { decode(Library(format=2).bytes()) }
        assertFails { decode(Library(listOf(Book("Bad",pages=emptyList()))).bytes()) }
        assertFalse(Config(dx=0).valid())
        assertFalse(Config(ymin=1).valid())
        assertFalse(Config(xmax=1000).valid())
    }
    @Test fun storageRecovery() {
        val dir=Files.createTempDirectory("pixel-test").toFile()
        try {
            val a=Library(samples().books.sortedBy { it.key })
            dir.resolve("library.json").writeBytes(a.bytes())
            val store=Store(dir)
            assertEquals(a,store.read())
            store.write(a)
            assertFalse(dir.resolve("library.json").exists())
            val first=a.books.first()
            val edited=first.copy(title="Zmieniony").change()
            val b=Library(a.books.map { if(it.key==first.key) edited else it })
            store.write(b)
            assertEquals(b,Store(dir).read())
            dir.resolve("books/${first.key}.json").writeText("broken")
            assertEquals(a,Store(dir).read())
            store.write(Library(b.books.drop(1)))
            assertEquals(b.books.drop(1),Store(dir).read().books)
        } finally { dir.deleteRecursively() }
    }
    @Test fun importCountsOtherBooksAndTrash() {
        val original=Book("A")
        val edited=original.copy(review="ś".repeat(300)).change()
        val trashed=Book("B",review="a".repeat(500),deleted=true)
        val library=Library(listOf(original,trashed))
        val limit=Library(listOf(edited,trashed)).bytes().size
        library.checkImport(edited,limit)
        assertFails { library.checkImport(edited,limit-1) }
        Library(listOf(original)).checkImport(edited,limit-1)
    }
    @Test fun revisionMerge() {
        val book=Book("A")
        fun one(b:Book)=Library(listOf(b))
        val x=book.copy(title="B").change()
        val y=book.copy(title="C").change()
        assertEquals(one(x),merge(one(book),one(x)))
        assertEquals(one(x),merge(one(x),one(book)))
        val both=merge(one(x),one(y))
        assertEquals(2,both.books.size)
        assertEquals(both,merge(one(y),one(x)))
        assertEquals(both,merge(both,one(y)))
        assertEquals(both,merge(both,both))
        assertTrue(merge(one(x),one(book.copy(deleted=true).change())).books.any { !it.deleted && it.title.startsWith("B") })
    }
    @Test fun inkUndoAndShapes() {
        val editor=Editor(Computer(),Book("Scratch")) {}
        with(editor) {
            viewport=Offset(WIDTH,HEIGHT)
            down(Offset(10f,20f)); move(Offset(30f,40f)); up()
            assertEquals(2,page.items.single().pts.size)
            choose(Tool.Erase); down(Offset(20f,30f)); up()
            assertTrue(page.items.isEmpty())
            history(true); assertEquals(1,page.items.size)
            history(false); assertTrue(page.items.isEmpty())
            choose(Tool.Axes); axes=Config(0,8,0,8); down(Offset(100f,100f)); move(Offset(900f,900f)); up()
            choose(Tool.Line); snap=true; down(Offset(298f,503f)); move(Offset(503f,898f)); up()
            assertEquals(listOf(Pt(300f,500f),Pt(500f,900f)),page.items.last().pts)
            choose(Tool.Select); down(Offset(100f,100f)); move(Offset(950f,950f)); up()
            duplicate(); assertEquals(4,page.items.distinctBy { it.key }.size)
            // Undo covers the whole notebook: on a fresh page it returns to the page of the last change.
            val first=page.key
            insert(listOf(Page())); assertTrue(canUndo); assertNotEquals(first,page.key)
            history(true); assertEquals(first,page.key); assertEquals(2,page.items.size)
            assertNotNull(flash)
        }
    }
    @Test fun axesFollowThePaperGrid() {
        val a=Item(Tool.Axes,listOf(Pt(0f,0f),Pt(1f,1f)),config=Config()).fitAxes(Pt(100f,100f),Pt(300f,250f))
        assertEquals(listOf(Pt(92f,92f),Pt(284f,236f)),a.pts)
        assertEquals(4,a.config.xmax-a.config.xmin); assertEquals(3,a.config.ymax-a.config.ymin)
        assertTrue(a.config.xmin<0 && a.config.xmax>0)
        // Never smaller than two units, even when dragged backwards.
        val b=a.fitAxes(Pt(100f,100f),Pt(80f,80f))
        assertEquals(listOf(Pt(-4f,-4f),Pt(92f,92f)),b.pts)
        // Growing step by step, as while drawing, keeps the origin where the chosen range puts it.
        var c=a
        for(x in 150..400 step 7) c=c.fitAxes(Pt(100f,100f),Pt(x.toFloat(),x.toFloat()),Config())
        assertEquals(-c.config.xmin,c.config.xmax); assertEquals(-c.config.ymin,c.config.ymax)
    }
    @Test fun axesGripsMoveTheOriginAndRescale() {
        val a=Item(Tool.Axes,listOf(Pt(0f,0f),Pt(480f,480f)),config=Config())
        val (origin,xTick,yTick)=a.axesHandles()
        assertEquals(Pt(240f,240f),origin); assertEquals(Pt(288f,240f),xTick); assertEquals(Pt(240f,192f),yTick)
        // The origin goes to the nearest whole unit; the range keeps its length.
        val moved=a.dragAxes(0,Pt(50f,430f),false).config
        assertEquals(Config(-1,9,-1,9),moved)
        // Dragging the "1" tick twice as far halves the range.
        val wide=a.dragAxes(1,Pt(336f,240f),false).config
        assertEquals(-2,wide.xmin); assertEquals(3,wide.xmax); assertEquals(-5,wide.ymin)
        // With the paper grid, a unit is a whole number of squares.
        assertEquals(a.dragAxes(2,Pt(240f,144f),false).config,a.dragAxes(2,Pt(240f,147f),true).config)
        with(Editor(Computer(),Book("Ax",pages=listOf(Page(items=listOf(a))))) {}) {
            viewport=Offset(WIDTH,HEIGHT)
            choose(Tool.Select); selected=setOf(a.key)
            val at=Offset(startX+origin.x*scale*zoom,shift.y+(top(index)+origin.y)*scale*zoom)
            down(at); move(at+Offset(-190f*scale*zoom,190f*scale*zoom)); up()
            assertEquals(Config(-1,9,-1,9),page.items.single().config)
            history(true); assertEquals(Config(),page.items.single().config)
            // Right after drawing, with the XY tool still active, the grips work too.
            choose(Tool.Axes); selected=setOf(a.key)
            val tick=Offset(startX+xTick.x*scale*zoom,shift.y+(top(index)+xTick.y)*scale*zoom)
            down(tick); move(tick+Offset(48f*scale*zoom,0f)); up()
            assertEquals(3,page.items.single().config.xmax); assertEquals(1,page.items.size)
        }
    }
    @Test fun selectionFrameTouchesAndFingerTapPicks() {
        val line=Item(Tool.Pen,listOf(Pt(100f,100f),Pt(400f,100f)))
        val rect=Item(Tool.Rect,listOf(Pt(500f,500f),Pt(700f,700f)))
        assertTrue(line.touches(SelectionFrame(200f,80f,220f,120f)))
        assertFalse(line.touches(SelectionFrame(200f,110f,220f,130f)))
        assertTrue(rect.touches(SelectionFrame(690f,690f,800f,800f)))
        // A diagonal stroke whose bounding box overlaps the frame but whose ink misses it.
        val diagonal=Item(Tool.Pen,listOf(Pt(0f,0f),Pt(300f,300f)))
        assertFalse(diagonal.touches(SelectionFrame(200f,0f,300f,100f)))
        with(Editor(Computer(),Book("Tap",pages=listOf(Page(items=listOf(line,rect))))) {}) {
            viewport=Offset(WIDTH,HEIGHT)
            fun screen(p:Pt)=Offset(startX+p.x*scale*zoom,shift.y+(top(index)+p.y)*scale*zoom)
            choose(Tool.Select)
            down(screen(Pt(380f,90f))); move(screen(Pt(450f,150f))); up()
            assertEquals(setOf(line.key),selected)
            choose(Tool.Pen)
            assertFalse(tap(screen(Pt(800f,1000f))))
            assertFalse(tap(screen(Pt(250f,100f)))); assertEquals(Tool.Pen,tool)
            assertTrue(tap(screen(Pt(600f,600f)))); assertEquals(Tool.Select,tool); assertEquals(setOf(rect.key),selected)
            // Tapping empty paper puts the pen back.
            down(screen(Pt(800f,1000f))); up(); assertEquals(Tool.Pen,tool)
            transform(Offset.Zero,Offset.Zero,.1f); assertEquals(.5f,zoom)
        }
    }
    @Test fun newStrokesReuseThePageTexture() {
        val a=Item(Tool.Pen,listOf(Pt(0f,0f),Pt(1f,1f)))
        val b=Item(Tool.Pen,listOf(Pt(2f,2f),Pt(3f,3f)))
        val page=Page(items=listOf(a))
        assertEquals(emptyList(),appended(page,page))
        assertEquals(listOf(b),appended(page,page.copy(items=page.items+b)))
        assertNull(appended(page,page.copy(items=listOf(a.moved(Pt(1f,0f))))))
        assertNull(appended(page,page.copy(items=listOf(a,b),paper=Paper.Grid)))
        assertNull(appended(page.copy(items=listOf(a,b)),page))
    }
    @Test fun scribbleDeletesOnlyWhatItCovers() {
        val word=Item(Tool.Pen,(0..20).map { Pt(100f+it*5f,200f+(if(it%2==0)0f else 10f)) })
        val far=Item(Tool.Pen,listOf(Pt(500f,500f),Pt(560f,520f)))
        val zigzag=(0..24).map { Pt(if(it%2==0) 95f else 205f,195f+it*0.8f) }
        assertEquals(listOf(word),scribbled(zigzag,listOf(word,far)))
        // A fast stroke has only its turning points; the segments between them still count.
        val sparse=(0..16).map { Pt(if(it%2==0) 80f else 220f,195f+it) }
        assertEquals(listOf(word),scribbled(sparse,listOf(word,far)))
        // Handwriting such as "mmm" or "W" moves steadily along its long side, so it never counts as a scribble.
        val mmm=(0..30).map { Pt(100f+it*4f,200f+(it%6)*6f) }
        assertTrue(scribbled(mmm,listOf(word)).isEmpty())
        val w=listOf(Pt(0f,0f),Pt(10f,40f),Pt(20f,0f),Pt(30f,40f),Pt(40f,0f)).flatMap { p -> List(3) { p } }
        assertTrue(scribbled(w,listOf(word)).isEmpty())
    }
    @Test fun pageDeleteIsUndoneAndTabsRememberTheirPage() {
        val store=Store(Files.createTempDirectory("tabs").toFile())
        val pages=listOf(Page(section="A"),Page(section="A"),Page(section="B"),Page(section="B"))
        val book=Book("T",pages=pages)
        with(Editor(Computer(),book,store=store) {}) {
            viewport=Offset(WIDTH,HEIGHT)
            go(1); openSection("B"); assertEquals(2,index)
            go(3); openSection("A"); assertEquals(1,index)
            openSection("B"); assertEquals(3,index)
            deletePage(); assertEquals(3,this.book.pages.size); assertNotNull(notice)
            history(true); assertEquals(pages.map { it.key },this.book.pages.map { it.key })
        }
    }
    @Test fun toolSettingsSurviveRestart() {
        val dir=Files.createTempDirectory("prefs").toFile()
        val store=Store(dir)
        with(Editor(Computer(),Book("A"),store=store) {}) { scribbleErase=false; eraserRadius=30f }
        store.flush()
        with(Editor(Computer(),Book("B"),store=Store(dir)) {}) {
            assertFalse(scribbleErase); assertEquals(30f,eraserRadius)
        }
    }
    @Test fun pageChangesKeepEditorStateConsistent() {
        val seen=mutableListOf<String>()
        val image=Item(Tool.Image,listOf(Pt(0f,0f),Pt(100f,100f)),text="x")
        val pages=listOf(Page(items=listOf(image),section="W"),Page(section="W"),Page(section="W"))
        with(Editor(Computer(),Book("B",pages=pages),null,{ seen+=it }) {}) {
            selected=setOf(image.key); startCrop(); assertNotNull(cropping)
            go(1); assertNull(cropKey)
            // Deleting a page records the page now shown as the last viewed one.
            deletePage(); assertEquals(0,index); assertEquals(pages[0].key,seen.last())
            // Undo brings back content but keeps the tab's current name.
            change(page.copy(items=page.items+Item(Tool.Pen,listOf(Pt(1f,1f),Pt(2f,2f)))))
            renameSection("Wykłady"); history(true)
            assertEquals("Wykłady",page.section); assertEquals(listOf(image),page.items)
        }
    }
    @Test fun sections() {
        val editor=Editor(Computer(),Book("T",pages=listOf(Page(section="W"),Page(section="C"),Page(section="W")))) {}
        with(editor) {
            assertEquals(listOf("W","C"),sections)
            step(1); assertEquals(2,index)
            insert(listOf(Page())); assertEquals("W",page.section); assertEquals(3,index)
            openSection("C"); assertEquals(1,index); step(1); assertEquals(1,index)
            addSection("Lab"); assertEquals(listOf(4),inSection)
            renameSection("Laboratorium"); assertEquals(listOf("W","C","Laboratorium"),sections)
            go(3); deletePage(); assertEquals(2,index); assertEquals(4,book.pages.size)
            go(0); deletePage(); assertEquals(1,index); assertEquals("W",page.section)
        }
    }
    @Test fun continuousPages() {
        val pages=List(3) { Page() }
        val seen=mutableListOf<String>()
        val editor=Editor(Computer(),Book("C",pages=pages),pages[2].key,{ seen+=it }) {}
        with(editor) {
            assertEquals(2,index)
            resize(WIDTH,HEIGHT)
            assertEquals(-2*(HEIGHT+GAP),shift.y)
            transform(Offset(500f,500f),Offset(0f,HEIGHT+GAP),1f)
            assertEquals(1,index); assertEquals(listOf(pages[1].key),seen)
            down(Offset(10f,HEIGHT+GAP+20f)); move(Offset(30f,HEIGHT+GAP+40f)); up()
            assertEquals(2,index); assertEquals(20f,book.pages[2].items.single().pts.first().y)
            assertTrue(book.pages[1].items.isEmpty())
        }
    }
    @Test fun updates() {
        assertTrue(newer("v0.10.0","0.9.9"))
        assertFalse(newer("v0.1.0","0.1.0"))
        assertFalse(newer("v0.2.0","1.0.0"))
        assertFails { newer("v1.0.0-rc","0.1.0") }
    }
    private fun exchange(wrongCode:Boolean) {
        val port=ServerSocket(0).use { it.localPort }
        val code=pairingCode()
        val host=CompletableFuture.supplyAsync { hostOnce(Library(listOf(Book("A"))),code,port) }
        Thread.sleep(250)
        val client=runCatching { joinOnce(Library(listOf(Book("B"))),"127.0.0.1",if(wrongCode)pairingCode() else code,port) }
        val server=runCatching { host.get(5,TimeUnit.SECONDS) }
        if(wrongCode) { assertTrue(client.isFailure); assertTrue(server.isFailure) }
        else { assertEquals(server.getOrThrow(),client.getOrThrow()); assertEquals(2,client.getOrThrow().books.size) }
    }
    @Test fun encryptedLan()=exchange(false)
    @Test fun wrongKey()=exchange(true)
}
