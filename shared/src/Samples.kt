package pixel

private fun label(x:Int,y:Int,s:String,size:Int=24,color:Long=WHITE) =
    Item(Tool.Text,listOf(Pt(x.toFloat(),y.toFloat()),Pt(x+s.length*size*.57f,y+size*1.35f)),color,size.toFloat(),s)
private fun shape(t:Tool,x:Int,y:Int,w:Int,h:Int,c:Long,weight:Float=3f) =
    Item(t,listOf(Pt(x.toFloat(),y.toFloat()),Pt((x+w).toFloat(),(y+h).toFloat())),c,weight)

fun samples():Library {
    val math=listOf(
        label(68,62,"01    /    PROGRAMOWANIE LINIOWE",17,MINT),
        label(68,105,"Obszar dopuszczalny",43),
        label(68,183,"Znajdź maksimum funkcji  f(x, y) = 3x + 2y",25),
        shape(Tool.Line,68,248,859,0,0xff3c4554,2f),
        label(68,310,"Ograniczenia",24,VIOLET),
        label(68,381,"x + y ≤ 6",30,BLUE),label(68,441,"2x + y ≤ 8",30,GOLD),
        label(68,501,"x, y ≥ 0",27),label(68,630,"Punkt przecięcia",21,VIOLET),
        label(68,680,"P = (2, 4)",32,MINT),
        shape(Tool.Axes,405,318,480,480,WHITE,2f).copy(config=Config(0,8,0,8)),
        Item(Tool.Polygon,listOf(Pt(405f,798f),Pt(645f,798f),Pt(525f,558f),Pt(405f,438f)),MINT,3f,fill=true),
        shape(Tool.Line,405,438,360,360,BLUE,4f),shape(Tool.Line,405,318,240,480,GOLD,4f),
        shape(Tool.Ellipse,517,550,16,16,MINT,4f).copy(fill=true),
        label(552,510,"P (2, 4)",22,MINT),
        shape(Tool.Rect,68,900,860,145,MINT,2f).copy(fill=true),
        label(100,926,"WYNIK",16,MINT),label(100,964,"f(2, 4) = 3 · 2 + 2 · 4 = 14",30),
        label(68,1120,"Do powtórki",24,VIOLET),label(68,1180,"Dlaczego wystarczy sprawdzić wierzchołki?",24))
    val logic=listOf(
        label(68,62,"02    /    LOGIKA",17,GOLD), label(68,105,"Alternatywa wykluczająca",40),
        label(68,198,"A ⊕ B = (A ∨ B) ∧ ¬(A ∧ B)",30,MINT),
        shape(Tool.Table,70,320,480,400,WHITE,2f).copy(config=Config(0,3,0,5)),
        label(620,328,"XOR",33,GOLD),label(620,408,"Tylko jedno",24),label(620,448,"wejście ma",24),label(620,488,"wartość 1.",24)
    )+listOf("AB⊕","000","011","101","110").flatMapIndexed { i,row ->
        row.mapIndexed { j,c -> label(140+j*160,342+i*80,c.toString(),26,if(j==2) MINT else WHITE) }
    }
    // A second device should not add another set of examples to the library.
    fun demo(n:Int,name:String,subject:String,items:List<Item>):Book {
        val key="example-$n"
        val first=Page(items.mapIndexed { i,item -> item.copy(key="$key-$i") },key="$key-page")
        return Book(name,subject,if(n==1)listOf(first,Page(key="$key-blank")) else listOf(first),
            key=key, revision="$key-v1", edited=0L)
    }
    return Library(listOf(demo(1,"Obszar dopuszczalny","Optymalizacja",math),
        demo(2,"Bramki logiczne","Elektronika",logic),demo(3,"Ćwiczenia","Matematyka",emptyList())))
}
