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
}
