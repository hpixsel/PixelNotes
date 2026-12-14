package pixel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.test.*

class SelectionTests {
    @Test fun groupOutlineMatchesTransformedVectors() {
        val ink=Item(Tool.Pen,List(1000) { Pt((it%40)*10f,(it/40)*12f) })
        val objects=listOf(ink,picture,stroke,ObjectTransform(degrees=25f).apply(picture))
        val hull=groupHull(objects)
        assertTrue(hull.size<20)
        val frame=objects.bounds()!!
        for(angle in listOf(0f,31f,-75f,90f,170f)) {
            val t=ObjectTransform(frame.center,17f,29f,.65f,.65f,angle)
            assertEquals(objects.map(t::apply).bounds(),t.frame(frame,hull))
        }
        val dots=listOf(ink.copy(pts=List(5) { Pt(3f,4f) }))
        val t=ObjectTransform(degrees=35f)
        assertEquals(dots.map(t::apply).bounds(),t.frame(dots.bounds()!!,groupHull(dots)))
    }

    @Test fun transparentGroupLayerFollowsPivotAndPreservesOffPageInk() = kotlinx.coroutines.runBlocking {
        val density=Density(1f)
        val measurer=TextMeasurer(createFontFamilyResolver(),density,LayoutDirection.Ltr)
        val items=listOf(Item(Tool.Pen,listOf(Pt(-10f,40f)),width=12f))
        val window=groupWindow(items.bounds()!!,1500)
        val layer=TransformLayers(renderLayer(items,null,window,density,measurer) { null },window,groupHull(items))
        val output=ImageBitmap(200,200)
        val t=ObjectTransform(Pt(20f,60f),40f,80f,2f,2f,90f)
        CanvasDrawScope().draw(density,LayoutDirection.Ltr,Canvas(output),Size(200f,200f)) {
            drawGroup(layer,t)
        }
        val pixels=output.toPixelMap()
        assertTrue(pixels[100,80].alpha>.9f)
        assertEquals(0f,pixels[20,60].alpha)
        val huge=groupWindow(SelectionFrame(-50000f,-70000f,85000f,95000f),1600)
        assertTrue(huge.width in 1..2048 && huge.height in 1..2048)
    }

    @Test fun movingLargeSelectionPreservesOtherItemsAndUndo() {
        val group=List(500) { stroke.copy(key=id()) }
        with(editor(picture,*group.toTypedArray())) {
            selected=group.map { it.key }.toSet()
            val original=page
            down(Offset(238f,215f))
            move(Offset(280f,245f))
            cancel()
            assertEquals(original,page)
            assertFalse(canUndo)
            down(Offset(238f,215f))
            move(Offset(280f,245f))
            up()
            assertEquals(picture,page.items.first())
            assertEquals(group.map { it.moved(Pt(42f,30f)) },page.items.drop(1))
            history(true)
            assertEquals(original,page)
            assertFalse(canUndo)
        }
    }

    @Test fun zoomedPdfPreviewKeepsTransparencyTextAndAxes() = kotlinx.coroutines.runBlocking {
        val density=Density(1f)
        val measurer=TextMeasurer(createFontFamilyResolver(),density,LayoutDirection.Ltr)
        val items=listOf(
            Item(Tool.Text,listOf(Pt(120f,110f)),text="Test",width=18f),
            Item(Tool.Axes,listOf(Pt(120f,160f),Pt(280f,260f))),
            Item(Tool.Marker,listOf(Pt(120f,290f),Pt(280f,290f)),width=8f))
        val page=Page(items,pdf="a".repeat(64))
        val pixels=renderPreview(page,ZoomWindow(2f,200,200,400,400),density,measurer) { null }.toPixelMap()
        assertEquals(0f,pixels[5,5].alpha)
        assertTrue((20..80).any { y -> (40..160).any { x -> pixels[x,y].alpha>0f } })
        assertTrue(pixels[200,220].alpha>0f)
        assertEquals(.36f,pixels[200,380].alpha,.01f)
    }

    @Test fun selectionFrameTracksEditsAndUndo() {
        with(editor(picture)) {
            val before=selectionBounds!!
            styleSelected { it.moved(Pt(50f,0f)) }
            assertEquals(before.left+50f,selectionBounds!!.left)
            history(true)
            selected=setOf(picture.key)
            assertEquals(before,selectionBounds)
            selected=emptySet()
            assertNull(selectionBounds)
        }
    }

    @Test fun rotatedAndMirroredBitmapSurvivesPngExport() {
        val platform=Computer()
        val density=Density(1f)
        val measurer=TextMeasurer(createFontFamilyResolver(),density,LayoutDirection.Ltr)
        val source=ImageBitmap(20,10)
        CanvasDrawScope().draw(density,LayoutDirection.Ltr,Canvas(source),Size(20f,10f)) {
            drawRect(Color.Red)
            drawRect(Color.Blue,Offset(10f,0f),Size(10f,10f))
        }
        val encoded=imageItem(platform.png(source),2f).copy(pts=picture.pts)
        val rotated=ObjectTransform(Pt(300f,250f),sx=-1f,degrees=90f).apply(encoded)
        val lib=Library(listOf(Book("Test",pages=listOf(Page(listOf(rotated))))))
        val editor=Editor(platform,decode(lib.bytes()).books.single()) {}
        val output=ImageBitmap(500,500)
        CanvasDrawScope().draw(density,LayoutDirection.Ltr,Canvas(output),Size(500f,500f)) {
            paint(editor.page.items.single(),measurer,editor::image)
        }
        val pixels=platform.bitmap(platform.png(output)).toPixelMap()
        assertEquals(Color.Blue,pixels[300,190])
        assertEquals(Color.Red,pixels[300,310])
        assertEquals(0f,pixels[220,250].alpha)
    }

    private val picture=Item(Tool.Image,listOf(Pt(200f,200f),Pt(400f,300f)),text="AA==")
    private val stroke=Item(Tool.Pen,listOf(Pt(230f,210f,.4f),Pt(245f,220f)))
    private fun editor(vararg items:Item)=Editor(Computer(),Book("test",pages=listOf(Page(items.toList())))) {}.apply {
        resize(WIDTH,HEIGHT)
        choose(Tool.Select)
        selected=items.map { it.key }.toSet()
    }
    private fun Editor.grip(g:Grip)=selection.bounds()!!.handles(handleUnit,canStretch).getValue(g).offset()

    @Test fun dragCornerKeepsRatioAndCommitsOnlyOnce() {
        with(editor(picture)) {
            val p=grip(Grip.SE)
            down(p)
            move(p+Offset(80f,20f))
            assertFalse(canUndo)
            assertNotNull(preview)
            move(p+Offset(110f,60f))
            up()
            val item=page.items.single()
            assertEquals(200f,item.left)
            assertEquals(200f,item.top)
            assertEquals(500f,item.right)
            assertEquals(350f,item.bottom)
            history(true)
            assertFalse(canUndo)
            assertEquals(picture,page.items.single())
            history(false)
            assertEquals(item,page.items.single())
        }
    }

    @Test fun multipleTapsToggleOverlappingObjectsWithoutMovingThem() {
        with(editor(picture,stroke)) {
            selected=emptySet()
            multiPick=true
            fun tap(x:Float,y:Float) { down(Offset(x,y)); up() }
            tap(330f,275f)
            assertEquals(setOf(picture.key),selected)
            tap(230f,210f)
            assertEquals(2,selected.size)
            tap(230f,210f)
            assertEquals(setOf(picture.key),selected)
            assertFalse(canUndo)
        }
    }

    @Test fun stretchCancelMoveAndGroup() {
        with(editor(picture)) {
            val p=grip(Grip.Right)
            down(p); move(p+Offset(110f,0f)); cancel()
            assertEquals(picture,selection.single())
            down(p); move(p+Offset(110f,0f)); up()
            assertEquals(500f,selection.single().right)
            assertEquals(300f,selection.single().bottom)
        }
        with(editor(picture,stroke)) {
            assertFalse(canStretch)
            down(Offset(310f,250f)); move(Offset(340f,280f)); up()
            assertEquals(listOf(picture,stroke).map { it.moved(Pt(30f,30f)) },selection)
            val group=selection
            val point=grip(Grip.Rotate)
            val center=selection.bounds()!!.center.offset()
            down(point); move(center+Offset(100f,0f)); up()
            val rotated=selection.first()
            assertEquals(90f,rotated.localBox().angle,.001f)
            assertEquals(picture.text,rotated.text)
            assertEquals(.4f,selection.last().pts.first().force)
            assertEquals(2,selection.last().pts.size)
            val db=Library(listOf(book))
            assertEquals(db,decode(db.bytes()))
            history(true)
            assertEquals(group,page.items)
        }
    }

    @Test fun transformedBoxesKeepContentsAndLocalHitTesting() {
        for(tool in listOf(Tool.Image,Tool.Text,Tool.Rect,Tool.Ellipse,Tool.Axes,Tool.Table)) {
            val original=picture.copy(tool=tool)
            val rotated=ObjectTransform(Pt(300f,250f),sx=-1f,degrees=45f).apply(original)
            assertEquals(original.text,rotated.text)
            val local=rotated.localBox()
            assertEquals(-1f,local.handedness)
            assertEquals(200f,local.w,.001f)
            assertEquals(100f,local.h,.001f)
            assertTrue(rotated.hit(Pt(300f,250f),1f))
            assertFalse(rotated.hit(Pt(rotated.left,rotated.top),1f))
            assertEquals(50f,local.local(local.world(Pt(50f,30f))).x,.001f)
        }
    }
    @Test fun cropKeepsTheChosenPartInPlace() {
        // Dragging the right edge in by a quarter and the whole crop down, clamped to the image.
        var c=FULL_CROP.dragCrop(setOf(Grip.Right),Pt(-.25f,0f))
        assertEquals(SelectionFrame(0f,0f,.75f,1f),c)
        assertEquals(c,c.dragCrop(emptySet(),Pt(0f,.5f)))
        c=SelectionFrame(.5f,.5f,1f,1f)
        assertEquals(setOf(Grip.Left,Grip.Top),c.grab(Pt(.51f,.49f),.03f,.03f))
        assertNull(c.grab(Pt(.1f,.1f),.03f,.03f))
        val image=Item(Tool.Image,listOf(Pt(100f,100f),Pt(300f,200f)),text="a")
        assertEquals(listOf(Pt(200f,150f),Pt(300f,200f)),image.cropped(c,"b").pts)
        // A 90° rotated image keeps four corners and the crop follows its own axes.
        val turned=image.copy(pts=listOf(Pt(300f,100f),Pt(300f,300f),Pt(200f,300f),Pt(200f,100f)))
        val cut=turned.cropped(c,"b")
        assertEquals(4,cut.pts.size)
        assertEquals(Pt(250f,200f),cut.pts[0])
        assertEquals(Pt(200f,300f),cut.pts[2])
    }
}
