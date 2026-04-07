package com.example.myapp

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.load
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
// 追加: 実験的APIを使用するためのインポート
// 理由: ビルドログで指摘された ExperimentalSerializationApi の警告を抑制し、明示的に許可するため。
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import java.text.SimpleDateFormat
import java.util.*

// --- データモデル ---
@Serializable
data class WeatherResponse(
    val forecasts: List<Forecast>,
    val description: Description,
    val publicTimeFormatted: String
)

@Serializable
data class Description(val text: String)

@Serializable
data class Forecast(
    val dateLabel: String, val telop: String, val date: String,
    val image: WeatherImage, val temperature: Temperature
)

@Serializable
data class Temperature(val min: TempDetail?, val max: TempDetail?)

@Serializable
data class TempDetail(val celsius: String?)

@Serializable
data class WeatherImage(val url: String)

data class City(val name: String, val code: String)

interface WeatherApiService {
    @GET("api/forecast/city/{cityCode}")
    suspend fun getWeather(@Path("cityCode") cityCode: String): WeatherResponse
}

// --- アダプター ---
class WeatherAdapter(private val forecasts: List<Forecast>) :
    RecyclerView.Adapter<WeatherAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val dateText: TextView = view.findViewById(R.id.dateText)
        val telopText: TextView = view.findViewById(R.id.telopText)
        val weatherIcon: ImageView = view.findViewById(R.id.weatherIcon)
        val maxTempText: TextView = view.findViewById(R.id.maxTempText)
        val minTempText: TextView = view.findViewById(R.id.minTempText)
        val cardRoot: View = view.findViewById(R.id.cardRoot)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_weather, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = forecasts[position]

        val sdfInput = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val dateObj = sdfInput.parse(item.date) ?: Date()
        val calendar = Calendar.getInstance().apply { time = dateObj }
        val sdfOutput = SimpleDateFormat("yyyy年MM月dd日(E)", Locale.JAPANESE)
        holder.dateText.text = sdfOutput.format(dateObj)

        val dayOfWeek = calendar.get(Calendar.DAY_OF_WEEK)
        when {
            dayOfWeek == Calendar.SUNDAY -> holder.dateText.setTextColor(Color.RED)
            dayOfWeek == Calendar.SATURDAY -> holder.dateText.setTextColor(Color.BLUE)
            else -> holder.dateText.setTextColor(Color.BLACK)
        }

        holder.telopText.text = item.telop

        val maxC = item.temperature.max?.celsius ?: "--"
        val minC = item.temperature.min?.celsius ?: "--"
        holder.maxTempText.text = "${maxC}℃↑"
        holder.minTempText.text = "${minC}℃↓"

        if ((maxC.toIntOrNull() ?: 0) >= 30) {
            holder.maxTempText.setTypeface(null, Typeface.BOLD)
            holder.maxTempText.textSize = 18f
        } else {
            holder.maxTempText.setTypeface(null, Typeface.NORMAL)
            holder.maxTempText.textSize = 14f
        }

        holder.itemView.post {
            val parentHeight = (holder.itemView.parent as View).height
            if (parentHeight > 0) {
                val params = holder.cardRoot.layoutParams as ViewGroup.MarginLayoutParams
                val itemHeight = (parentHeight / 3) - (params.topMargin + params.bottomMargin)
                params.height = itemHeight
                holder.cardRoot.layoutParams = params
            }
        }

        val imageLoader = ImageLoader.Builder(holder.itemView.context).components { add(SvgDecoder.Factory()) }.build()
        holder.weatherIcon.load(item.image.url.replace("http://", "https://"), imageLoader)
    }

    override fun getItemCount() = forecasts.size
}

// --- メイン画面 ---
class MainActivity : AppCompatActivity() {

    private lateinit var weatherService: WeatherApiService
    private lateinit var recyclerView: RecyclerView
    private lateinit var descriptionTextView: TextView
    private lateinit var titleTextView: TextView
    private lateinit var publicTimeTextView: TextView

    private val cities = listOf(
        City("那覇", "471010"), City("東京", "130010"), City("大阪", "270000"),
        City("札幌", "016010"), City("福岡", "400010"), City("名古屋", "230010")
    )
    private val PREF_NAME = "WeatherAppPrefs"
    private val KEY_CITY_CODE = "last_city_code"

    private var isAlertShown = false

    // 更新前: Retrofitの初期化処理
    /*
    val retrofit = Retrofit.Builder()
        .baseUrl("https://weather.tsukumijima.net/")
        .client(client)
        .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
        .build()
    */
    
    // 更新後: @OptIn アノテーションを付与
    // 理由: 使用している kotlinx.serialization の機能（Json設定やConverter）が、現在のライブラリ構成において「実験的」とみなされており、ビルド警告を解消するため。
    @OptIn(ExperimentalSerializationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        titleTextView = findViewById(R.id.titleText)
        recyclerView = findViewById(R.id.weatherRecyclerView)
        descriptionTextView = findViewById(R.id.descriptionText)
        publicTimeTextView = findViewById(R.id.publicTimeText)
        
        recyclerView.layoutManager = LinearLayoutManager(this)

        val client = OkHttpClient.Builder().build()
        val retrofit = Retrofit.Builder()
            .baseUrl("https://weather.tsukumijima.net/")
            .client(client)
            .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
            .build()
        weatherService = retrofit.create(WeatherApiService::class.java)

        if (savedInstanceState != null) {
            isAlertShown = savedInstanceState.getBoolean("is_alert_shown", false)
        }

        val lastCode = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).getString(KEY_CITY_CODE, cities[0].code)
        fetchWeather(cities.find { it.code == lastCode } ?: cities[0])

        findViewById<Button>(R.id.settingsButton).setOnClickListener { showCitySelectionDialog() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("is_alert_shown", isAlertShown)
    }

    private fun fetchWeather(city: City) {
        titleTextView.text = "${city.name}の天気予報"
        getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().putString(KEY_CITY_CODE, city.code).apply()

        lifecycleScope.launch {
            try {
                val response = weatherService.getWeather(city.code)
                recyclerView.adapter = WeatherAdapter(response.forecasts)
                publicTimeTextView.text = "発表時刻: ${response.publicTimeFormatted}"
                descriptionTextView.text = response.description.text

                if (response.forecasts.size > 1 && response.forecasts[1].telop.contains("雨")) {
                    if (!isAlertShown) {
                        showRainAlert()
                    }
                }
            } catch (e: Exception) {
                descriptionTextView.text = "エラー: ${e.message}"
            }
        }
    }

    private fun showRainAlert() {
        isAlertShown = true
        AlertDialog.Builder(this)
            .setTitle("雨予報アラート")
            .setMessage("明日は雨の予報です。傘を準備しましょう！")
            .setPositiveButton("了解", null)
            .setCancelable(false)
            .show()
    }

    private fun showCitySelectionDialog() {
        AlertDialog.Builder(this)
            .setTitle("都市を選択")
            .setItems(cities.map { it.name }.toTypedArray()) { _, i -> 
                isAlertShown = false 
                fetchWeather(cities[i]) 
            }
            .show()
    }
}
