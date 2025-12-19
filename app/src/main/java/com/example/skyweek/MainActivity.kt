package com.example.skyweek

import android.os.Bundle
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.*
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var cityEdit: EditText
    private lateinit var getWeatherBtn: Button
    private lateinit var lastCityLabel: TextView

    private lateinit var tempText: TextView
    private lateinit var descriptionText: TextView
    private lateinit var detailsText: TextView
    private lateinit var weatherIcon: ImageView

    private lateinit var progressBar: ProgressBar
    private lateinit var loadBar: ProgressBar
    private lateinit var weatherCard: View

    private lateinit var cityDB: JSONArray

    // оффлайн кэш погоды
    private val savedWeather = HashMap<String, JSONObject>()
    private val savedTime = HashMap<String, Long>()

    // сколько часов держать погоду
    private val HOLD_HOURS = 3

    private val historyKey = "city_history"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        cityEdit = findViewById(R.id.cityEdit)
        getWeatherBtn = findViewById(R.id.getWeatherBtn)
        lastCityLabel = findViewById(R.id.lastCityLabel)

        tempText = findViewById(R.id.tempText)
        descriptionText = findViewById(R.id.descriptionText)
        detailsText = findViewById(R.id.detailsText)
        weatherIcon = findViewById(R.id.weatherIcon)

        progressBar = findViewById(R.id.progressBar)
        loadBar = findViewById(R.id.loadBar)
        weatherCard = findViewById(R.id.weatherCard)
        weatherCard.visibility = View.INVISIBLE

        loadCityDB()
        loadLastCity()

        getWeatherBtn.setOnClickListener {
            val city = cityEdit.text.toString().trim()

            if (city.isEmpty()) {
                Toast.makeText(this, "Введите название города", Toast.LENGTH_SHORT).show()
            } else {
                saveLastCity(city)
                generateWeather(city)
            }
        }
    }

    // загружаем базу городов
    private fun loadCityDB() {
        val input = resources.openRawResource(R.raw.city_db)
        val reader = BufferedReader(InputStreamReader(input))
        val text = reader.readText()
        cityDB = JSONArray(text)
    }

    // поиск координат в базе
    private fun findCity(city: String): Pair<Double, Double>? {
        val lower = city.lowercase()
        for (i in 0 until cityDB.length()) {
            val obj = cityDB.getJSONObject(i)
            if (obj.getString("city").lowercase() == lower) {
                return Pair(obj.getDouble("lat"), obj.getDouble("lon"))
            }
        }
        return null
    }

    private fun saveLastCity(city: String) {
        val prefs = getSharedPreferences("skyweek_prefs", MODE_PRIVATE)
        prefs.edit().putString(historyKey, city).apply()
        lastCityLabel.text = "Недавно: $city"
    }

    private fun loadLastCity() {
        val prefs = getSharedPreferences("skyweek_prefs", MODE_PRIVATE)
        val lastCity = prefs.getString(historyKey, "нет")
        lastCityLabel.text = "Недавно: $lastCity"
    }

    // --------------------------------------
    // ОФФЛАЙН ПОГОДА (генерация + кэш 3 часа)
    // --------------------------------------
    private fun generateWeather(city: String) {

        val coords = findCity(city)
        if (coords == null) {
            Toast.makeText(this, "Город не найден", Toast.LENGTH_SHORT).show()
            return
        }

        val key = city.lowercase()

        // если погода уже сохранена и срок не истёк
        if (savedWeather.containsKey(key) && savedTime.containsKey(key)) {

            val now = System.currentTimeMillis()
            val savedAt = savedTime[key]!!

            val hoursPassed = (now - savedAt) / (1000 * 60 * 60)

            if (hoursPassed < HOLD_HOURS) {
                // возвращаем сохранённую погоду
                showWeather(savedWeather[key]!!)
                return
            }
        }

        CoroutineScope(Dispatchers.IO).launch {

            withContext(Dispatchers.Main) {
                progressBar.visibility = View.VISIBLE
                loadBar.visibility = View.VISIBLE
                loadBar.progress = 0
            }

            // имитация загрузки для анимации
            val barJob = launch(Dispatchers.Main) {
                var p = 0
                while (isActive) {
                    delay(18)
                    p += 3
                    if (p > 100) p = 100
                    loadBar.progress = p
                }
            }

            delay(400)

            // --- Генерация погоды ---
            val lat = coords.first

            val temp = calculateTemperature(lat)
            val feels = temp - Random.nextInt(0, 3)
            val humidity = Random.nextInt(40, 90)
            val pressure = Random.nextInt(730, 760)
            val wind = Random.nextDouble(0.5, 6.0)
            val description = randomCondition()
            val icon = pickIcon(description)

            val data = JSONObject().apply {
                put("temp", temp)
                put("feels", feels)
                put("humidity", humidity)
                put("pressure", pressure)
                put("wind", wind)
                put("description", description)
                put("icon", icon)
            }

            // сохраняем погоду и время
            savedWeather[key] = data
            savedTime[key] = System.currentTimeMillis()

            withContext(Dispatchers.Main) {
                progressBar.visibility = View.GONE
                loadBar.visibility = View.GONE
                barJob.cancel()

                showWeather(data)
            }
        }
    }

    // показываем погоду на экране
    private fun showWeather(data: JSONObject) {

        val temp = data.getInt("temp")
        val feels = data.getInt("feels")
        val humidity = data.getInt("humidity")
        val pressure = data.getInt("pressure")
        val wind = data.getDouble("wind")
        val description = data.getString("description")
        val icon = data.getInt("icon")

        tempText.text = "$temp°C"
        descriptionText.text = description

        detailsText.text =
            "Ощущается как: $feels°C\n" +
                    "Ветер: ${"%.1f".format(wind)} м/с\n" +
                    "Влажность: $humidity%\n" +
                    "Давление: $pressure мм"

        weatherIcon.setImageResource(icon)

        weatherCard.visibility = View.VISIBLE
        weatherCard.startAnimation(
            AnimationUtils.loadAnimation(this, R.anim.fade_in_slide_up)
        )
    }

    // реалистичная темп по сезонам
    private fun calculateTemperature(lat: Double): Int {
        val month = Calendar.getInstance().get(Calendar.MONTH) + 1

        val base = when (month) {
            12, 1, 2 -> -15   // зима
            3, 4 -> 5         // ранняя весна
            5 -> 14
            6, 7, 8 -> 25     // лето
            9 -> 15
            10 -> 6
            11 -> -3
            else -> 0
        }

        val noise = Random.nextInt(-5, 6)
        return base + noise
    }

    private fun randomCondition(): String {
        val list = listOf("Ясно", "Облачно", "Пасмурно", "Дождь", "Туман", "Снег")
        return list.random()
    }

    private fun pickIcon(desc: String): Int {
        return when {
            desc.contains("Ясно") -> R.drawable.ic_sun
            desc.contains("Облачно") -> R.drawable.ic_cloud
            desc.contains("Пасмурно") -> R.drawable.ic_cloud
            desc.contains("Дождь") -> R.drawable.ic_rain
            desc.contains("Снег") -> R.drawable.ic_snow
            else -> R.drawable.ic_cloud
        }
    }
}
