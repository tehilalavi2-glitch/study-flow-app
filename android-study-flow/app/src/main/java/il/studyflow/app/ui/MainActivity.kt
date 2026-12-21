package il.studyflow.app.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import il.studyflow.app.R
import il.studyflow.app.databinding.ActivityMainBinding

/**
 * הפעילות הראשית של STUDY FLOW.
 * כופה כיווניות RTL מלאה ומנהלת ניווט בין 5 המודולים המרכזיים ללא WebView.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        binding.root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        setContentView(binding.root)

        setupBottomNavigation()

        if (savedInstanceState == null) {
            showFragment(HomeFragment(), TAG_HOME)
        }
    }

    private fun setupBottomNavigation() {
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> {
                    showFragment(HomeFragment(), TAG_HOME)
                    true
                }
                R.id.nav_calendar -> {
                    showFragment(CalendarFragment(), TAG_CALENDAR)
                    true
                }
                R.id.nav_tasks -> {
                    showFragment(TasksExamsFragment(), TAG_TASKS)
                    true
                }
                R.id.nav_timer -> {
                    showFragment(TimerFragment(), TAG_TIMER)
                    true
                }
                R.id.nav_progress -> {
                    showFragment(ProgressAssistantFragment(), TAG_PROGRESS)
                    true
                }
                else -> false
            }
        }
    }

    fun navigateToTimer() {
        binding.bottomNavigation.selectedItemId = R.id.nav_timer
    }

    private fun showFragment(fragment: Fragment, tag: String) {
        val current = supportFragmentManager.findFragmentById(R.id.fragment_container)
        if (current?.tag == tag) return

        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment, tag)
            .commit()
    }

    companion object {
        private const val TAG_HOME = "home"
        private const val TAG_CALENDAR = "calendar"
        private const val TAG_TASKS = "tasks"
        private const val TAG_TIMER = "timer"
        private const val TAG_PROGRESS = "progress"
    }
}
