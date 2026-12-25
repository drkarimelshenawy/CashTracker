package com.cashtracker.app

import com.cashtracker.app.domain.Customer

import java.util.Locale

/** Exact normalized matches prevent accidental duplicates; approximate matches are suggestions only. */
internal object CatalogSearch {
    fun normalize(value:String):String=java.text.Normalizer.normalize(value,java.text.Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{M}ـ]"),"")
        .replace(Regex("[أإآٱ]"),"ا").replace('ى','ي').replace('ة','ه').trim().replace(Regex("\\s+")," ")
    private fun distance(a:String,b:String):Int{
        var prev=IntArray(b.length+1){it}
        for(i in a.indices){val row=IntArray(b.length+1);row[0]=i+1
            for(j in b.indices)row[j+1]=minOf(row[j]+1,prev[j+1]+1,prev[j]+(if(a[i]==b[j])0 else 1))
            prev=row
        }
        return prev.last()
    }
    fun matches(items:List<Customer>,query:String):List<Customer>{
        val q=normalize(query)
        fun rank(item:Customer):Int{
            val n=normalize(item.name)
            return when{
                q.isEmpty()->0
                n==q->0
                n.startsWith(q)->1
                n.contains(q)->2
                q.length>=3&&q.length<=120&&n.split(' ').any{word->word.length<=120&&distance(q,word.take(q.length))<=(if(q.length>=7)2 else 1)}->3
                q.length>=4&&q.length<=120&&n.length<=120&&distance(q,n)<=(if(q.length>=7)2 else 1)->4
                else->99
            }
        }
        return items.map{it to rank(it)}.filter{it.second<99}.sortedWith(compareBy<Pair<Customer,Int>>{it.second}).map{it.first}
    }
}
